package ru.hotel.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.account.AccountService;
import ru.hotel.booking.BookingService;
import ru.hotel.booking.BookingService.CreateBooking;
import ru.hotel.booking.StayService;
import ru.hotel.catalog.CatalogService;
import ru.hotel.catalog.CatalogService.RoomForm;

@Controller
class ReceptionController {
    private final AccountService accounts;
    private final CatalogService catalog;
    private final BookingService bookings;
    private final StayService stays;

    ReceptionController(AccountService accounts, CatalogService catalog, BookingService bookings, StayService stays) {
        this.accounts = accounts;
        this.catalog = catalog;
        this.bookings = bookings;
        this.stays = stays;
    }

    @GetMapping("/reception/rooms")
    String rooms(Model model) {
        model.addAttribute("rooms", catalog.rooms());
        model.addAttribute("types", catalog.types());
        model.addAttribute("today", catalog.today());
        return "reception-rooms";
    }

    @PostMapping("/reception/rooms")
    String room(@RequestParam(required = false) Long id, @Valid @ModelAttribute RoomForm form,
                RedirectAttributes redirect) {
        catalog.saveRoom(id, form);
        redirect.addFlashAttribute("notice", "Номер сохранен.");
        return "redirect:/reception/rooms";
    }

    @GetMapping("/reception/bookings")
    String bookings(Model model) {
        LocalDate today = catalog.today();
        model.addAttribute("bookings", bookings.all());
        model.addAttribute("guests", accounts.guests());
        model.addAttribute("rooms", catalog.rooms());
        model.addAttribute("today", today);
        model.addAttribute("tomorrow", today.plusDays(1));
        model.addAttribute("requestKey", UUID.randomUUID());
        return "reception-bookings";
    }

    @PostMapping("/reception/bookings")
    String book(@RequestParam long guestId, @Valid @ModelAttribute CreateBooking form, RedirectAttributes redirect) {
        var result = bookings.create(guestId, form);
        redirect.addFlashAttribute("notice", "Создана бронь " + result.booking().reference() + ".");
        return "redirect:/reception/bookings";
    }

    @PostMapping("/reception/bookings/{id}/cancel")
    String cancel(@PathVariable long id, RedirectAttributes redirect) {
        stays.cancel(id);
        redirect.addFlashAttribute("notice", "Бронь отменена.");
        return "redirect:/reception/bookings";
    }

    @PostMapping("/reception/bookings/{id}/check-in")
    String checkIn(@PathVariable long id, RedirectAttributes redirect) {
        long stayId = stays.checkIn(id);
        redirect.addFlashAttribute("notice", "Заселение выполнено. Проживание № " + stayId + ".");
        return "redirect:/reception/stays";
    }

    @GetMapping("/reception/stays")
    String stays(Model model) {
        model.addAttribute("stays", stays.all());
        model.addAttribute("reception", true);
        model.addAttribute("today", catalog.today());
        return "stays";
    }

    @PostMapping("/reception/stays/{id}/extend")
    String extend(@PathVariable long id, @RequestParam LocalDate checkOut, RedirectAttributes redirect) {
        stays.extend(id, checkOut);
        redirect.addFlashAttribute("notice", "Дата выезда обновлена.");
        return "redirect:/reception/stays";
    }

    @PostMapping("/reception/stays/{id}/check-out")
    String checkOut(@PathVariable long id, RedirectAttributes redirect) {
        stays.checkOut(id);
        redirect.addFlashAttribute("notice", "Выезд оформлен. Задание доступно службе уборки.");
        return "redirect:/reception/stays";
    }
}
