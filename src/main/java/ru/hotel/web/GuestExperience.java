package ru.hotel.web;

import static ru.hotel.web.HotelException.conflict;
import static ru.hotel.web.HotelException.invalid;
import static ru.hotel.web.HotelException.missing;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GuestExperience {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;

    GuestExperience(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    record Profile(long id, String fullName, String loginName, String email, String phone, boolean enabled) { }
    record ProfileForm(@NotBlank @Size(max = 160) String fullName,
                       @NotNull @Pattern(regexp = "[0-9+() .-]{0,20}") String phone) { }
    record PasswordForm(@NotBlank @Size(max = 72) String currentPassword,
                        @NotBlank @Size(min = 8, max = 72) String newPassword,
                        @NotBlank @Size(max = 72) String confirmPassword) { }
    record ReviewForm(@Min(1) @Max(5) int rating, @NotBlank @Size(max = 2000) String body) { }
    record Review(long id, int rating, String body, OffsetDateTime createdAt, String reply,
                  String author, String roomType) { }
    record Reply(@NotBlank @Size(max = 2000) String body) { }
    record Thread(long id, long guestId, String guestName, String latestMessage) { }
    record Message(long senderId, String senderName, String body, OffsetDateTime createdAt) { }
    record MessageForm(@NotBlank @Size(max = 3000) String body) { }
    record Payment(long bookingId, BigDecimal amount, String method, OffsetDateTime recordedAt) { }
    record PaymentForm(@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                       @NotBlank @Pattern(regexp = "CASH|CARD|TRANSFER") String method,
                       @NotNull UUID requestKey) { }
    private record Balance(String status, BigDecimal due) { }

    private static final String PROFILE = """
            select u.id, u.full_name, u.login_name, u.email, coalesce(p.phone, '') as phone, u.enabled
            from users u left join guest_profiles p on p.guest_id=u.id
            """;
    private static final String REVIEWS = """
            select rv.id,rv.rating,rv.body,rv.created_at,rv.reply,
                   split_part(u.full_name, ' ', 1) as author,t.name as room_type
            from stay_reviews rv join stays s on s.id=rv.stay_id join bookings b on b.id=s.booking_id
            join users u on u.id=b.guest_id join rooms r on r.id=s.room_id join room_types t on t.id=r.room_type_id
            """;
    private static final String THREADS = """
            select t.id,t.guest_id,u.full_name as guest_name,
                   (select m.body from support_messages m where m.thread_id=t.id order by m.id desc limit 1) latest_message
            from support_threads t join users u on u.id=t.guest_id
            """;

    Profile profile(long id) {
        return jdbc.sql(PROFILE + " where u.id=?").param(id).query(Profile.class).single();
    }

    List<Profile> clients() {
        return jdbc.sql(PROFILE + " join roles r on r.id=u.role_id where r.code='GUEST' order by u.full_name,u.id")
                .query(Profile.class).list();
    }

    @Transactional
    void saveProfile(long guestId, ProfileForm form) {
        jdbc.sql("update users set full_name=? where id=?").params(form.fullName().strip(), guestId).update();
        jdbc.sql("""
                insert into guest_profiles(guest_id,phone) values(?,?)
                on conflict(guest_id) do update set phone=excluded.phone
                """).params(guestId, form.phone().strip()).update();
    }

    @Transactional
    void changePassword(long guestId, PasswordForm form) {
        if (!form.newPassword().equals(form.confirmPassword())) {
            throw invalid("Новые пароли не совпадают.");
        }
        if (form.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || form.newPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("Пароль должен содержать не более 72 байт.");
        }
        String current = jdbc.sql("select password_hash from users where id=? for update")
                .param(guestId).query(String.class).single();
        if (!passwords.matches(form.currentPassword(), current)) {
            throw invalid("Текущий пароль указан неверно.");
        }
        jdbc.sql("update users set password_hash=? where id=?").params(passwords.encode(form.newPassword()), guestId)
                .update();
    }

    List<Review> reviews(boolean newestOnly) {
        return jdbc.sql(REVIEWS + (newestOnly ? " order by rv.id desc limit 6" : " order by rv.id desc"))
                .query(Review.class).list();
    }

    List<Review> reviewsForType(long type) {
        return jdbc.sql(REVIEWS + " where t.id=? order by rv.id desc").param(type).query(Review.class).list();
    }

    List<Long> reviewedStays(long guest) {
        return jdbc.sql("""
                select rv.stay_id from stay_reviews rv join stays s on s.id=rv.stay_id
                join bookings b on b.id=s.booking_id where b.guest_id=?
                """).param(guest).query(Long.class).list();
    }

    void review(long guest, long stay, ReviewForm form) {
        int added = jdbc.sql("""
                insert into stay_reviews(stay_id,rating,body)
                select s.id,?,? from stays s join bookings b on b.id=s.booking_id
                where s.id=? and b.guest_id=? and s.check_out_date is not null
                on conflict(stay_id) do nothing
                """).params(form.rating(), form.body().strip(), stay, guest).update();
        if (added == 0) {
            throw conflict("Отзыв можно оставить один раз после собственного проживания.");
        }
    }

    void reply(long admin, long review, Reply form) {
        int changed = jdbc.sql("update stay_reviews set reply=?,replied_by=?,replied_at=now() where id=?")
                .params(form.body().strip(), admin, review).update();
        if (changed == 0) {
            throw missing("Отзыв не найден.");
        }
    }

    List<Thread> threads() {
        return jdbc.sql(THREADS + """
                 order by (select max(m.id) from support_messages m where m.thread_id=t.id) desc nulls last
                """).query(Thread.class).list();
    }

    Thread guestThread(long guest) {
        return jdbc.sql(THREADS + " where t.guest_id=?").param(guest).query(Thread.class).optional().orElse(null);
    }

    Thread thread(long id) {
        return jdbc.sql(THREADS + " where t.id=?").param(id).query(Thread.class).optional()
                .orElseThrow(() -> missing("Переписка не найдена."));
    }

    List<Message> messages(long thread) {
        return jdbc.sql("""
                select m.sender_id, u.full_name as sender_name,m.body,m.created_at
                from support_messages m join users u on u.id=m.sender_id
                where m.thread_id=? order by m.id
                """).param(thread).query(Message.class).list();
    }

    @Transactional
    long start(long guest, MessageForm form) {
        jdbc.sql("insert into support_threads(guest_id) values(?) on conflict(guest_id) do nothing").param(guest)
                .update();
        long thread = guestThread(guest).id();
        send(guest, thread, form);
        return thread;
    }

    void send(long sender, long thread, MessageForm form) {
        jdbc.sql("insert into support_messages(thread_id,sender_id,body) values(?,?,?)")
                .params(thread, sender, form.body().strip()).update();
    }

    List<Payment> payments(long booking) {
        return jdbc.sql("select booking_id,amount,method,recorded_at from booking_payments where booking_id=? order by id")
                .param(booking).query(Payment.class).list();
    }

    @Transactional
    void recordPayment(long clerk, long booking, PaymentForm form) {
        jdbc.sql("select id from bookings where id=? for update").param(booking).query(Long.class).optional()
                .orElseThrow(() -> missing("Бронь не найдена."));
        var previous = jdbc.sql("select booking_id,amount,method,recorded_at from booking_payments where request_key=?")
                .param(form.requestKey()).query(Payment.class).optional();
        if (previous.isPresent()) {
            var payment = previous.get();
            if (payment.bookingId() == booking && payment.amount().compareTo(form.amount()) == 0
                    && payment.method().equals(form.method())) {
                return;
            }
            throw conflict("Ключ платежа уже использован для другой операции.");
        }
        var balance = jdbc.sql("""
                select b.status, coalesce(s.final_amount,b.planned_amount) -
                (select coalesce(sum(amount),0) from booking_payments where booking_id=b.id) as due
                from v_booking_details b left join v_stay_history s on s.booking_id=b.id where b.id=?
                """).param(booking).query(Balance.class).single();
        if (balance.status().equals("CANCELLED") || form.amount().compareTo(balance.due()) > 0) {
            throw conflict("Оплата недоступна или превышает остаток по бронированию.");
        }
        jdbc.sql("insert into booking_payments(booking_id,recorded_by,amount,method,request_key) values(?,?,?,?,?)")
                .params(booking, clerk, form.amount(), form.method(), form.requestKey()).update();
    }
}
