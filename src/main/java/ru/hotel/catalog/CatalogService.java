package ru.hotel.catalog;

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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Справочники, номерной фонд и подбор доступных номеров. */
@Service
public class CatalogService {
    private final JdbcClient jdbc;

    public CatalogService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record RoomType(long id, String code, String name, int capacity, BigDecimal basePrice,
                           String description, List<Long> amenityIds) { }
    public record Amenity(long id, String code, String name) { }
    public record Room(long id, String number, long roomTypeId, String typeName, LocalDate inServiceFrom,
                       String operationalStatus, String cleaningState) { }
    public record AvailableRoom(long id, String number, String type, int capacity, BigDecimal nightlyPrice) { }

    public record TypeForm(
            @NotBlank @Size(max = 30) String code,
            @NotBlank @Size(max = 120) String name,
            @Min(1) @Max(32767) int capacity,
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal basePrice,
            @Size(max = 4000) String description,
            List<@NotNull @Min(1) Long> amenityIds) { }

    public record AmenityForm(@NotBlank @Size(max = 40) String code,
                              @NotBlank @Size(max = 120) String name) { }

    public record RoomForm(
            @NotBlank @Size(max = 12) String number,
            @Min(1) long roomTypeId,
            @NotNull LocalDate inServiceFrom,
            @NotBlank @Pattern(regexp = "AVAILABLE|MAINTENANCE") String operationalStatus) { }

    public record Search(@NotNull LocalDate checkIn, @NotNull LocalDate checkOut,
                         @Min(1) @Max(32767) int guestCount) { }

    public LocalDate today() {
        return jdbc.sql("select hotel_today()").query(LocalDate.class).single();
    }

    public void validateDates(LocalDate checkIn, LocalDate checkOut) {
        if (checkIn == null || checkOut == null || checkIn.isBefore(today()) || !checkOut.isAfter(checkIn)) {
            throw invalid("Дата заезда должна быть не раньше сегодняшней, а выезд — после заезда.");
        }
    }

    public List<AvailableRoom> available(Search query) {
        validateDates(query.checkIn(), query.checkOut());
        return jdbc.sql("select * from find_available_rooms(?, ?, ?)")
                .params(query.checkIn(), query.checkOut(), query.guestCount())
                .query((row, i) -> new AvailableRoom(row.getLong("room_id"), row.getString("room_number"),
                        row.getString("type_name"), row.getInt("capacity"), row.getBigDecimal("price"))).list();
    }

    public List<Room> rooms() {
        return jdbc.sql("""
                select r.id,r.number,r.room_type_id,t.name as type_name,r.in_service_from,
                       r.operational_status,r.cleaning_state
                from rooms r join room_types t on t.id=r.room_type_id order by r.number
                """).query(Room.class).list();
    }

    public List<RoomType> types() {
        return jdbc.sql("""
                select t.*, (select array_agg(a.amenity_id order by a.amenity_id)
                from room_type_amenities a where a.room_type_id=t.id) amenity_ids
                from room_types t order by t.name, t.id
                """).query((row, i) -> {
                    var amenities = row.getArray("amenity_ids");
                    List<Long> ids = amenities == null ? List.of() : List.of((Long[]) amenities.getArray());
                    return new RoomType(row.getLong("id"), row.getString("code"), row.getString("name"),
                            row.getInt("capacity"), row.getBigDecimal("base_price"), row.getString("description"), ids);
                }).list();
    }

    public List<Amenity> amenities() {
        return jdbc.sql("select id,code,name from amenities order by name,id").query(Amenity.class).list();
    }

    @Transactional
    public void saveType(Long id, TypeForm form) {
        var parameters = Map.of("code", form.code().strip(), "name", form.name().strip(),
                "capacity", form.capacity(), "price", form.basePrice(),
                "description", form.description() == null ? "" : form.description().strip());
        long typeId;
        if (id == null) {
            typeId = jdbc.sql("""
                    insert into room_types(code,name,capacity,base_price,description)
                    values (:code,:name,:capacity,:price,:description) returning id
                    """).params(parameters).query(Long.class).single();
        } else {
            checkChange(jdbc.sql("""
                    update room_types set code=:code,name=:name,capacity=:capacity,base_price=:price,
                    description=:description where id=:id
                    """).params(parameters).param("id", id).update());
            typeId = id;
        }
        jdbc.sql("delete from room_type_amenities where room_type_id=?").param(typeId).update();
        if (form.amenityIds() != null) {
            for (Long amenityId : form.amenityIds().stream().distinct().toList()) {
                jdbc.sql("insert into room_type_amenities(room_type_id,amenity_id) values (?,?)")
                        .params(typeId, amenityId).update();
            }
        }
    }

    public void saveAmenity(Long id, AmenityForm form) {
        if (id == null) {
            jdbc.sql("insert into amenities(code,name) values (?,?)")
                    .params(form.code().strip(), form.name().strip()).update();
        } else {
            checkChange(jdbc.sql("update amenities set code=?, name=? where id=?")
                    .params(form.code().strip(), form.name().strip(), id).update());
        }
    }

    public void saveRoom(Long id, RoomForm form) {
        var parameters = Map.of("number", form.number().strip(), "type", form.roomTypeId(),
                "date", form.inServiceFrom(), "status", form.operationalStatus());
        if (id == null) {
            jdbc.sql("""
                    insert into rooms(number,room_type_id,in_service_from,operational_status)
                    values (:number,:type,:date,:status)
                    """).params(parameters).update();
        } else {
            checkChange(jdbc.sql("""
                    update rooms set number=:number,room_type_id=:type,in_service_from=:date,operational_status=:status
                    where id=:id
                    """).params(parameters).param("id", id).update());
        }
    }

    private static void checkChange(int count) {
        if (count == 0) {
            throw missing("Запись не найдена.");
        }
    }
}
