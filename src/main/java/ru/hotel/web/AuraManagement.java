package ru.hotel.web;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import ru.hotel.booking.StayService;
import static ru.hotel.web.HotelException.invalid;

/** MobileSecurity checks ADMIN on every /admin/** request. */
@RestController
@RequestMapping("/api/mobile/v1")
public class AuraManagement {
    private final JdbcTemplate db;
    private final StayService stays;

    public AuraManagement(JdbcTemplate db, StayService stays) {
        this.db = db;
        this.stays = stays;
    }

    @GetMapping("/admin/{section:rooms|types|services|bookings|customers}")
    public List<Map<String,Object>> list(@PathVariable String section) {
        String sql = switch (section) {
            case "rooms" -> "select r.id,r.number,t.code,r.operational_status as status from rooms r join room_types t on t.id=r.room_type_id order by number";
            case "types" -> "select id,code,name,capacity,base_price as price,description from room_types order by code";
            case "services" -> "select code,title,description,price,enabled,included,days,location,coalesce(starts_at::text,'') as opening,coalesce(ends_at::text,'') as closing from aura_services order by code";
            case "bookings" -> "select id,reference,guest_name,room_number,check_in::text,check_out::text,status from v_booking_details order by id desc";
            case "customers" -> "select u.id,u.full_name,u.email from users u join roles r on r.id=u.role_id where r.code='GUEST' order by u.full_name";
            default -> throw invalid("Неизвестный раздел.");
        };
        return db.queryForList(sql);
    }

    @PostMapping("/admin/bookings/{id}/cancel")
    public void cancel(@PathVariable long id) { stays.cancel(id); }

    private static String field(Map<String,String> form, String key, int max) {
        String s = form.get(key);
        if (s == null || s.isBlank() || s.strip().length() > max) throw invalid("Проверьте обязательные поля и длину текста.");
        return s.strip();
    }

    @PostMapping("/profile")
    public void rename(Principal user, @RequestBody Map<String,String> form) {
        changed(db.update("update users set full_name=? where lower(email)=lower(?) and enabled",
                field(form,"name",160),user.getName()));
    }

    private static void changed(int n) {
        if (n != 1) throw invalid("Запись не найдена. Обновите список.");
    }

    @Transactional
    @PostMapping("/admin/{section:rooms|types|services}")
    public void save(@PathVariable String section, @RequestBody Map<String,String> form) {
        try {
            String code = field(form,"code",30);
            boolean create = !form.containsKey("id");
            if (section.equals("rooms")) {
                String number = field(form,"number",12);
                String status = field(form,"status",20);
                if (!Set.of("AVAILABLE","MAINTENANCE").contains(status)) throw invalid("Проверьте статус номера.");
                Long type = db.queryForObject("select max(id) from room_types where code=?",Long.class,code);
                if (type == null) throw invalid("Выберите тип номера.");
                if (create) {
                    db.update("insert into rooms(number,room_type_id,operational_status) values(?,?,?)",number,type,status);
                } else {
                    long id = Long.parseLong(form.get("id"));
                    if (db.queryForList("select id from rooms where id=? for update",id).isEmpty()) throw invalid("Номер не найден.");
                    if (!db.queryForList("select id from bookings where room_id=? and status in ('CONFIRMED','CHECKED_IN')",id).isEmpty())
                        throw invalid("Сначала завершите активные бронирования номера.");
                    changed(db.update("update rooms set number=?,room_type_id=?,operational_status=? where id=?",number,type,status,id));
                }
                return;
            }
            if (!code.matches("[A-Za-z0-9_-]{1,30}")) throw invalid("Код должен содержать латинские буквы, цифры, дефис или подчёркивание.");
            String amount = field(form,"price",13).replace(',','.');
            if (!amount.matches("[0-9]{1,10}([.][0-9]{1,2})?")) throw invalid("Укажите цену с точностью до копеек.");
            BigDecimal price = new BigDecimal(amount);
            String description = field(form,"description",2000);
            if (section.equals("types")) {
                String name = field(form,"name",120);
                int capacity = Integer.parseInt(field(form,"capacity",5));
                if (capacity < 1 || capacity > 32767 || price.signum() <= 0) throw invalid("Вместимость и цена должны быть положительными.");
                if (create) db.update("insert into room_types(code,name,capacity,base_price,description) values(?,?,?,?,?)",code,name,capacity,price,description);
                else {
                    long id = Long.parseLong(form.get("id"));
                    db.queryForList("select id from rooms where room_type_id=? order by id for update",id);
                    if (!db.queryForList("select b.id from bookings b join rooms r on r.id=b.room_id where r.room_type_id=? and b.status in ('CONFIRMED','CHECKED_IN') and b.guest_count>?",id,capacity).isEmpty())
                        throw invalid("Вместимость меньше числа гостей по действующей брони.");
                    changed(db.update("update room_types set name=?,capacity=?,base_price=?,description=? where id=? and code=?",name,capacity,price,description,id,code));
                }
                return;
            }
            String title = field(form,"title",120);
            if (create) db.update("insert into aura_services(code,title,description,price) values(?,?,?,?)",code,title,description,price);
            else if (!code.equals(form.get("id"))) throw invalid("Код услуги менять нельзя.");
            String a=form.getOrDefault("opening",""), b=form.getOrDefault("closing","");
            if (a.isBlank()!=b.isBlank() || !a.isBlank() && !java.time.LocalTime.parse(a).isBefore(java.time.LocalTime.parse(b))) throw invalid("Проверьте время работы.");
            changed(db.update("update aura_services set title=?,description=?,price=?,enabled=?,included=?,days=?,location=?,starts_at=nullif(?,'')::time,ends_at=nullif(?,'')::time where code=?",
                    title,description,price,flag(form,"enabled"),flag(form,"included"),form.getOrDefault("days",""),form.getOrDefault("location",""),a,b,code));
        } catch (NumberFormatException | java.time.DateTimeException e) {
            throw invalid("Проверьте числа и время.");
        }
    }

    private static boolean flag(Map<String,String> form, String key) {
        String value=field(form,key,5);
        if (!Set.of("true","false").contains(value)) throw invalid("Проверьте параметры услуги.");
        return Boolean.parseBoolean(value);
    }
}

