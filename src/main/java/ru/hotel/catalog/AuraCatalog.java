package ru.hotel.catalog;

import static ru.hotel.web.HotelException.invalid;
import static ru.hotel.web.HotelException.missing;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import ru.hotel.catalog.CatalogService.Search;

/** Номера и услуги, доступные сайту и мобильному клиенту. */
@Service
public class AuraCatalog {
    private final JdbcClient jdbc;
    private final CatalogService catalog;

    public AuraCatalog(JdbcClient jdbc, CatalogService catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    public record Room(long id, String number, String typeCode, String typeName, int capacity,
                       BigDecimal nightlyPrice, String description, boolean wifi) { }

    public record Extra(String code, String title, String description, String days, LocalTime startsAt,
                        LocalTime endsAt, String location, BigDecimal price, boolean included, boolean enabled) { }

    public record ExtraEdit(@NotBlank @Size(max = 120) String title,
                            @NotBlank @Size(max = 2000) String description,
                            @NotNull @Size(max = 100) String days, LocalTime startsAt, LocalTime endsAt,
                            @NotNull @Size(max = 160) String location,
                            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal price,
                            boolean included, boolean enabled) { }

    public List<Room> available(Search query, boolean wifi, String type, BigDecimal maxPrice) {
        catalog.validateDates(query.checkIn(), query.checkOut());
        return jdbc.sql("""
                select f.room_id as id, r.number, t.code as type_code, t.name as type_name, f.capacity,
                       f.price as nightly_price, t.description,
                       exists (select 1 from room_type_amenities ta join amenities a on ta.amenity_id=a.id
                               where ta.room_type_id=t.id and upper(a.code) in ('WIFI','WI-FI')) as wifi
                from find_available_rooms(?, ?, ?) f
                join rooms r on r.id=f.room_id join room_types t on t.id=r.room_type_id
                order by r.number
                """).params(query.checkIn(), query.checkOut(), query.guestCount()).query(Room.class).list()
                .stream().filter(room -> (!wifi || room.wifi()) && (type == null || type.isBlank()
                        || type.equalsIgnoreCase(room.typeCode())) && (maxPrice == null
                        || room.nightlyPrice().compareTo(maxPrice) <= 0)).toList();
    }

    public LocalDate today() {
        return catalog.today();
    }

    public int inventoryCount() {
        return catalog.rooms().size();
    }

    public List<Extra> extras(boolean enabledOnly) {
        return jdbc.sql("select * from aura_services where enabled or not ? order by code")
                .param(enabledOnly).query(Extra.class).list();
    }

    public Extra bookableExtra(String code) {
        return jdbc.sql("select * from aura_services where code=? and enabled for share")
                .param(code).query(Extra.class).optional()
                .orElseThrow(() -> invalid("Услуга сейчас недоступна."));
    }

    public void edit(String code, ExtraEdit form) {
        if ((form.endsAt() == null) != (form.startsAt() == null)
                || form.startsAt() != null && !form.endsAt().isAfter(form.startsAt())) {
            throw invalid("Укажите правильное время начала и окончания.");
        }
        int changed = jdbc.sql("""
                update aura_services set title=?, description=?, days=?, starts_at=?, ends_at=?,
                        location=?, price=?, included=?, enabled=? where code=?
                """).param(form.title().strip()).param(form.description().strip()).param(form.days().strip())
                .param(form.startsAt()).param(form.endsAt()).param(form.location().strip())
                .param(form.price()).param(form.included()).param(form.enabled()).param(code).update();
        if (changed == 0) {
            throw missing("Услуга не найдена.");
        }
    }
}
