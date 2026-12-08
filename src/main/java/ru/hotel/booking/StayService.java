package ru.hotel.booking;

import static ru.hotel.web.HotelException.conflict;
import static ru.hotel.web.HotelException.invalid;
import static ru.hotel.web.HotelException.missing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Команды ресепшена и журнал фактических проживаний. */
@Service
public class StayService {
    private final JdbcClient jdbc;

    public StayService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Stay(long id, long bookingId, String reference, String roomNumber, LocalDate checkInDate,
                       LocalDate checkOutDate, String status, BigDecimal finalAmount, BigDecimal preliminaryAmount) { }

    private record LockedBooking(long id, long roomId, String status, LocalDate checkOut) { }

    public List<Stay> history(long guestId) {
        return jdbc.sql("select * from v_stay_history where guest_id=? order by id desc").param(guestId)
                .query(Stay.class).list();
    }

    public List<Stay> all() {
        return jdbc.sql("select * from v_stay_history order by id desc").query(Stay.class).list();
    }

    @Transactional
    public void cancel(long bookingId) {
        LockedBooking booking = lockBooking(bookingId);
        if (booking.status().equals("CANCELLED")) {
            return;
        }
        if (!booking.status().equals("CONFIRMED")) {
            throw conflict("Отменить можно только подтвержденную бронь до заселения.");
        }
        jdbc.sql("update bookings set status='CANCELLED' where id=?").param(bookingId).update();
    }

    @Transactional
    public long checkIn(long bookingId) {
        LockedBooking booking = lockBooking(bookingId);
        if (booking.status().equals("CHECKED_IN")) {
            return jdbc.sql("select id from stays where booking_id=?").param(bookingId).query(Long.class).single();
        }
        if (!booking.status().equals("CONFIRMED")) {
            throw conflict("Заселение возможно только по подтвержденной брони.");
        }
        return jdbc.sql("insert into stays(booking_id,room_id) values (?,?) returning id")
                .params(bookingId, booking.roomId()).query(Long.class).single();
    }

    @Transactional
    public void extend(long stayId, LocalDate newCheckOut) {
        LockedBooking booking = lockBookingForStay(stayId);
        if (!booking.status().equals("CHECKED_IN")) {
            throw conflict("Продлить можно только активное проживание.");
        }
        if (newCheckOut == null || newCheckOut.isBefore(booking.checkOut())) {
            throw invalid("Для продления выберите более позднюю дату выезда.");
        }
        if (!newCheckOut.equals(booking.checkOut())) {
            jdbc.sql("update bookings set check_out=? where id=?").params(newCheckOut, booking.id()).update();
        }
    }

    @Transactional
    public void checkOut(long stayId) {
        LockedBooking booking = lockBookingForStay(stayId);
        if (booking.status().equals("COMPLETED")) {
            return;
        }
        if (!booking.status().equals("CHECKED_IN")) {
            throw conflict("Выезд возможен только для активного проживания.");
        }
        jdbc.sql("update stays set check_out_date=hotel_today() where id=?").param(stayId).update();
    }

    private LockedBooking lockBooking(long id) {
        return lock(jdbc.sql("select id,room_id,status,check_out from bookings where id=? for update").param(id)
                .query(LockedBooking.class).optional());
    }

    private LockedBooking lockBookingForStay(long stayId) {
        return lock(jdbc.sql("""
                select b.id,b.room_id,b.status,b.check_out from stays s join bookings b on b.id=s.booking_id
                where s.id=? for update of b
                """).param(stayId).query(LockedBooking.class).optional());
    }

    private static LockedBooking lock(Optional<LockedBooking> booking) {
        return booking.orElseThrow(() -> missing("Бронь или проживание не найдены."));
    }
}
