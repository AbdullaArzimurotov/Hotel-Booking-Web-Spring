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
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.hotel.catalog.AuraCatalog;
import ru.hotel.catalog.CatalogService;

/** Поиск, создание и чтение броней с единым контрактом для форм и API. */
@Service
public class BookingService {
    private final JdbcClient jdbc;
    private final CatalogService catalog;
    private final TransactionTemplate transactions;
    private final AuraCatalog aura;
    private final ObjectMapper json;

    public BookingService(JdbcClient jdbc, CatalogService catalog, TransactionTemplate transactions,
                          AuraCatalog aura, ObjectMapper json) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.transactions = transactions;
        this.aura = aura;
        this.json = json;
    }

    public record CreateBooking(@NotBlank @Size(max = 12) String roomNumber,
                                @NotNull LocalDate checkIn, @NotNull LocalDate checkOut,
                                @Min(1) @Max(32767) int guestCount, @NotNull UUID requestKey) { }

    public record Booking(long id, String reference, String guestName, String roomNumber, String roomType,
                          LocalDate checkIn, LocalDate checkOut, int guestCount, String status,
                          BigDecimal nightlyPrice, String currency, BigDecimal plannedAmount) { }

    public record Created(Booking booking, boolean replayed) { }

    public record Options(boolean breakfast, String paymentMethod, String airport, String flight,
                          LocalDateTime pickupAt, BigDecimal expectedTotal, List<String> extraCodes) {
        public Options(boolean breakfast, String paymentMethod, String airport, String flight, LocalDateTime pickupAt, BigDecimal expectedTotal) {
            this(breakfast,paymentMethod,airport,flight,pickupAt,expectedTotal,List.of());
        }
        public Options {
            extraCodes = extraCodes == null ? List.of() : extraCodes.stream().distinct().sorted().toList();
        }
        static final Options STANDARD = new Options(false, "PAY_AT_HOTEL", null, null, null, null);
    }

    public record BookedExtra(String code, String title, BigDecimal unitPrice, long quantity,
                              BigDecimal amount, String airport, String flight, LocalDateTime pickupAt) { }

    public record BookingInfo(Booking booking, String paymentMethod, List<BookedExtra> services) { }

    private record RequestRecord(long id, long guestId, String requestFingerprint) { }
    private record SelectedRoom(long id, BigDecimal nightlyPrice) { }

    public Created create(long guestId, CreateBooking form) {
        return create(guestId, form, Options.STANDARD);
    }

    public Created create(long guestId, CreateBooking form, Options options) {
        String reference = "B-" + form.requestKey().toString().replace("-", "");
        String room = form.roomNumber().strip();
        String fingerprint = fingerprint(room, form.checkIn(), form.checkOut(), form.guestCount(), options);

        var prior = findRequest(reference);
        if (prior.isPresent()) {
            return replay(prior.get(), guestId, fingerprint);
        }
        catalog.validateDates(form.checkIn(), form.checkOut());
        try {
            return transactions.execute(status -> insert(guestId, form, room, reference, fingerprint, options));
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

    public BookingInfo ownInfo(long guestId, long id) {
        return info(ownBooking(guestId, id));
    }

    public BookingInfo receptionInfo(long id) {
        var booking = jdbc.sql("select * from v_booking_details where id=?").param(id).query(Booking.class).optional()
                .orElseThrow(() -> missing("Бронь не найдена."));
        return info(booking);
    }

    private BookingInfo info(Booking booking) {
        return jdbc.sql("select payment_method, service_snapshot::text from bookings where id=?").param(booking.id())
                .query((row, i) -> new BookingInfo(booking, row.getString(1), decode(row.getString(2)))).single();
    }

    public List<Booking> all() {
        return jdbc.sql("select * from v_booking_details order by check_in desc,id desc").query(Booking.class).list();
    }

    private Created insert(long guest, CreateBooking entry, String room, String reference, String fingerprint,
                           Options options) {
        SelectedRoom selected = jdbc.sql("""
                select r.id,t.base_price as nightly_price from rooms r join room_types t on t.id=r.room_type_id
                where r.number=? for update of r for share of t
                """).param(room).query(SelectedRoom.class).optional()
                .orElseThrow(() -> invalid("Номер не найден."));
        long nights = ChronoUnit.DAYS.between(entry.checkIn(), entry.checkOut());
        var extras = new ArrayList<BookedExtra>();
        if (options.breakfast()) {
            extras.add(extra("BREAKFAST", nights, null, null, null));
        }
        if (options.pickupAt() != null) {
            extras.add(extra("TRANSFER", 1, options.airport(), options.flight(), options.pickupAt()));
        }
        for (String code : options.extraCodes()) {
            if ("BREAKFAST".equals(code) || "TRANSFER".equals(code)) throw invalid("Проверьте выбор услуги.");
            extras.add(extra(code, 1, null, null, null));
        }
        var serviceAmount = extras.stream().map(BookedExtra::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        var total = selected.nightlyPrice().multiply(BigDecimal.valueOf(nights)).add(serviceAmount);
        if (options.expectedTotal() != null && total.compareTo(options.expectedTotal()) != 0) {
            throw conflict("Цена изменилась. Обновите результаты поиска перед бронированием.");
        }
        long id = jdbc.sql("""
                insert into bookings(reference,guest_id,room_id,check_in,check_out,guest_count,request_fingerprint,
                    service_amount,service_snapshot,payment_method)
                values (?,?,?,?,?,?,?,?,cast(? as jsonb),?) returning id
                """).params(reference, guest, selected.id(), entry.checkIn(), entry.checkOut(), entry.guestCount(),
                        fingerprint, serviceAmount, encode(extras), options.paymentMethod())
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

    private String fingerprint(String room, LocalDate from, LocalDate to, int guests, Options options) {
        String value = room.length() + ":" + room + "|" + from + "|" + to + "|" + guests;
        if (!options.equals(Options.STANDARD)) {
            String encoded = encode(options);
            // Preserve fingerprints issued before optional services were added.
            if (options.extraCodes().isEmpty()) encoded = encoded.replace(",\"extraCodes\":[]", "");
            value += "|" + encoded;
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private BookedExtra extra(String code, long quantity, String airport, String flight, LocalDateTime when) {
        var service = aura.bookableExtra(code);
        BigDecimal unit = service.included() ? BigDecimal.ZERO : service.price();
        return new BookedExtra(code, service.title(), unit, quantity, unit.multiply(BigDecimal.valueOf(quantity)),
                airport, flight, when);
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<BookedExtra> decode(String value) {
        try {
            return List.of(json.readValue(value, BookedExtra[].class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
