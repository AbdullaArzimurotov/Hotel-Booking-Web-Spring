package ru.hotel.booking;

import static ru.hotel.web.HotelException.conflict;
import static ru.hotel.web.HotelException.invalid;
import static ru.hotel.web.HotelException.missing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.hotel.catalog.CatalogService;

/** Поиск, создание и чтение броней с единым контрактом для форм и API. */
@Service
public class BookingService {
    private final JdbcClient jdbc;
    private final CatalogService catalog;
    private final TransactionTemplate transactions;

    public BookingService(JdbcClient jdbc, CatalogService catalog, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.transactions = transactions;
    }

    public record CreateBooking(@NotBlank @Size(max = 12) String roomNumber,
                                @NotNull LocalDate checkIn, @NotNull LocalDate checkOut,
                                @Min(1) @Max(32767) int guestCount, @NotNull UUID requestKey) { }

    public record Booking(long id, String reference, String guestName, String roomNumber, String roomType,
                          LocalDate checkIn, LocalDate checkOut, int guestCount, String status,
                          BigDecimal nightlyPrice, String currency, BigDecimal plannedAmount) { }

    public record Created(Booking booking, boolean replayed) { }

    private record RequestRecord(long id, long guestId, String requestFingerprint) { }

    public Created create(long guestId, CreateBooking form) {
        String reference = "B-" + form.requestKey().toString().replace("-", "");
        String room = form.roomNumber().strip();
        String fingerprint = fingerprint(room, form.checkIn(), form.checkOut(), form.guestCount());

        var prior = findRequest(reference);
        if (prior.isPresent()) {
            return replay(prior.get(), guestId, fingerprint);
        }
        catalog.validateDates(form.checkIn(), form.checkOut());
        try {
            return transactions.execute(status -> insert(guestId, form, room, reference, fingerprint));
        } catch (DataIntegrityViolationException error) {
            return findRequest(reference).map(saved -> replay(saved, guestId, fingerprint))
                    .orElseThrow(() -> conflict("Не удалось оформить бронь. Проверьте доступность номера и гостя."));
        }
    }

    public List<Booking> ownBookings(long guestId) {
        return jdbc.sql("select * from v_booking_details where guest_id=? order by id desc")
                .param(guestId).query(Booking.class).list();
    }

    public Booking ownBooking(long guestId, long id) {
        return jdbc.sql("select * from v_booking_details where guest_id=? and id=?").params(guestId, id)
                .query(Booking.class).optional().orElseThrow(() -> missing("Бронь не найдена."));
    }

    public List<Booking> all() {
        return jdbc.sql("select * from v_booking_details order by check_in desc,id desc").query(Booking.class).list();
    }

    private Created insert(long guest, CreateBooking entry, String room, String reference, String fingerprint) {
        Long roomId = jdbc.sql("select id from rooms where number=?").param(room).query(Long.class).optional()
                .orElseThrow(() -> invalid("Номер не найден."));
        long id = jdbc.sql("""
                insert into bookings(reference,guest_id,room_id,check_in,check_out,guest_count,request_fingerprint)
                values (?,?,?,?,?,?,?) returning id
                """).params(reference, guest, roomId, entry.checkIn(), entry.checkOut(), entry.guestCount(), fingerprint)
                .query(Long.class).single();
        return new Created(ownBooking(guest, id), false);
    }

    private java.util.Optional<RequestRecord> findRequest(String reference) {
        return jdbc.sql("select id,guest_id,request_fingerprint from bookings where reference=?")
                .param(reference).query(RequestRecord.class).optional();
    }

    private Created replay(RequestRecord prior, long guest, String fingerprint) {
        if (prior.guestId() != guest || !fingerprint.equals(prior.requestFingerprint())) {
            throw conflict("Этот ключ запроса уже использован для другой брони.");
        }
        return new Created(ownBooking(guest, prior.id()), true);
    }

    private static String fingerprint(String room, LocalDate from, LocalDate to, int guests) {
        String value = room.length() + ":" + room + "|" + from + "|" + to + "|" + guests;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
