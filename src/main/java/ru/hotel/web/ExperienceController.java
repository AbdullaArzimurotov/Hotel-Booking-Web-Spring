package ru.hotel.web;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.account.Account;
import ru.hotel.account.AccountService;
import ru.hotel.booking.BookingService;
import ru.hotel.catalog.CatalogService;

@Controller
class ExperienceController {
    private final GuestExperience experience;
    private final AccountService accounts;
    private final BookingService bookings;
    private final CatalogService catalog;
    private final JdbcClient jdbc;

    ExperienceController(GuestExperience experience, AccountService accounts, BookingService bookings,
                         CatalogService catalog, JdbcClient jdbc) {
        this.experience = experience;
        this.accounts = accounts;
        this.bookings = bookings;
        this.catalog = catalog;
        this.jdbc = jdbc;
    }

    @GetMapping("/guest/profile")
    String profile(Principal principal, Model model) {
        model.addAttribute("profile", experience.profile(user(principal).id()));
        return "profile";
    }

    @PostMapping("/guest/profile")
    String profile(@Valid @ModelAttribute GuestExperience.ProfileForm form, Principal principal,
                   RedirectAttributes redirect) {
        experience.saveProfile(user(principal).id(), form);
        redirect.addFlashAttribute("notice", "Профиль сохранен.");
        return "redirect:/guest/profile";
    }

    @PostMapping("/guest/profile/password")
    String password(@Valid @ModelAttribute GuestExperience.PasswordForm form, Principal principal,
                    RedirectAttributes redirect) {
        experience.changePassword(user(principal).id(), form);
        redirect.addFlashAttribute("notice", "Пароль обновлен.");
        return "redirect:/guest/profile";
    }

    @PostMapping("/guest/stays/{id}/review")
    String review(@PathVariable long id, @Valid @ModelAttribute GuestExperience.ReviewForm form,
                  Principal principal, RedirectAttributes redirect) {
        experience.review(user(principal).id(), id, form);
        redirect.addFlashAttribute("notice", "Отзыв опубликован.");
        return "redirect:/guest/stays";
    }

    @GetMapping("/admin/reviews")
    String reviews(Model model) {
        model.addAttribute("reviews", experience.reviews(false));
        return "reviews";
    }

    @PostMapping("/admin/reviews/{id}/reply")
    String reply(@PathVariable long id, @Valid @ModelAttribute GuestExperience.Reply form, Principal principal) {
        experience.reply(user(principal).id(), id, form);
        return "redirect:/admin/reviews";
    }

    @GetMapping("/support")
    String support(Principal principal, Model model) {
        var account = user(principal);
        if (account.role().equals("RECEPTIONIST")) {
            model.addAttribute("threads", experience.threads());
            return "chat-inbox";
        }
        conversation(model, account, experience.guestThread(account.id()));
        return "chat-thread";
    }

    @PostMapping("/support")
    String openThread(@Valid @ModelAttribute GuestExperience.MessageForm form, Principal principal) {
        var account = user(principal);
        if (!account.role().equals("GUEST")) {
            throw HotelException.invalid("Сотрудник может ответить в существующей переписке.");
        }
        return "redirect:/support/" + experience.start(account.id(), form);
    }

    @GetMapping("/support/{id}")
    String thread(@PathVariable long id, Principal principal, Model model) {
        var account = user(principal);
        conversation(model, account, ownedThread(account, id));
        return "chat-thread";
    }

    @PostMapping("/support/{id}")
    String message(@PathVariable long id, @Valid @ModelAttribute GuestExperience.MessageForm form, Principal principal) {
        var account = user(principal);
        experience.send(account.id(), ownedThread(account, id).id(), form);
        return "redirect:/support/" + id;
    }

    private void conversation(Model model, Account account, GuestExperience.Thread thread) {
        model.addAttribute("thread", thread);
        model.addAttribute("messages", thread == null ? List.of() : experience.messages(thread.id()));
        model.addAttribute("sender", account.id());
    }

    private GuestExperience.Thread ownedThread(Account account, long id) {
        var thread = experience.thread(id);
        if (account.role().equals("GUEST") && !account.id().equals(thread.guestId())) {
            throw HotelException.missing("Переписка не найдена.");
        }
        return thread;
    }

    record Cell(String roomNumber, LocalDate day, String state) { }
    record ActiveGuest(String guestName, String roomNumber, LocalDate checkInDate, LocalDate checkOut,
                       long stayId, long bookingId) { }

    @GetMapping("/reception/calendar")
    String calendar(@RequestParam(required = false) LocalDate start, Model model) {
        var today = catalog.today();
        var first = start == null ? today : start;
        if (first.isBefore(today.minusYears(5)) || first.isAfter(today.plusYears(5))) {
            throw HotelException.invalid("Выберите период календаря в пределах пяти лет.");
        }
        var dates = first.datesUntil(first.plusDays(14)).toList();
        var grid = jdbc.sql("""
                select r.number as room_number, d.day,
                case when r.in_service_from>d.day or r.operational_status='MAINTENANCE' then 'maintenance'
                     when exists (select 1 from stays s where s.room_id=r.id and s.check_in_date<=d.day
                                  and (s.check_out_date>d.day or s.check_out_date is null and d.day<=hotel_today()))
                          then 'occupied'
                     when exists (select 1 from bookings b where b.room_id=r.id
                                  and b.status in ('CONFIRMED','CHECKED_IN') and b.period @> d.day) then 'reserved'
                     when r.cleaning_state='DIRTY' and d.day=hotel_today() then 'cleaning'
                     else 'available' end as state
                from rooms r cross join
                (select generate_series(cast(? as date)::timestamp,cast(? as date)::timestamp,interval '1 day')::date as day) d
                order by r.number,d.day
                """).params(first, first.plusDays(13)).query(Cell.class).list();
        model.addAttribute("dates", dates);
        model.addAttribute("rooms", grid.stream().map(Cell::roomNumber).distinct().toList());
        model.addAttribute("grid", grid.stream().collect(java.util.stream.Collectors.groupingBy(Cell::roomNumber)));
        model.addAttribute("start", first);
        return "calendar";
    }

    @GetMapping("/reception/guests")
    String guests(Model model) {
        model.addAttribute("guests", jdbc.sql("""
                select u.full_name as guest_name,r.number as room_number,s.check_in_date,b.check_out,
                       s.id as stay_id,b.id as booking_id
                from stays s join bookings b on b.id=s.booking_id join rooms r on r.id=s.room_id
                join users u on u.id=b.guest_id where s.check_out_date is null order by r.number
                """).query(ActiveGuest.class).list());
        return "current-guests";
    }

    @GetMapping("/reception/clients")
    String clients(Model model) {
        model.addAttribute("clients", experience.clients());
        return "clients";
    }

    @GetMapping("/reception/bookings/{id}/payments")
    String payments(@PathVariable long id, Model model) {
        model.addAttribute("info", bookings.receptionInfo(id));
        model.addAttribute("payments", experience.payments(id));
        model.addAttribute("requestKey", UUID.randomUUID());
        return "payments";
    }

    @PostMapping("/reception/bookings/{id}/payments")
    String payment(@PathVariable long id, @Valid @ModelAttribute GuestExperience.PaymentForm form,
                   Principal principal, RedirectAttributes redirect) {
        experience.recordPayment(user(principal).id(), id, form);
        redirect.addFlashAttribute("notice", "Оплата отмечена.");
        return "redirect:/reception/bookings/" + id + "/payments";
    }

    private Account user(Principal principal) {
        return accounts.requireActive(principal.getName());
    }
}
