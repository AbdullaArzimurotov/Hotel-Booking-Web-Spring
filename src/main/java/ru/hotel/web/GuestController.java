package ru.hotel.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.account.AccountService;
import ru.hotel.booking.BookingService;
import ru.hotel.booking.BookingService.CreateBooking;
import ru.hotel.booking.StayService;
import ru.hotel.catalog.CatalogService;

@Controller
class GuestController {
    private final AccountService accounts;
    private final BookingService bookings;
    private final StayService stays;
    private final CatalogService catalog;

    GuestController(AccountService accounts, BookingService bookings, StayService stays, CatalogService catalog) {
        this.accounts = accounts;
        this.bookings = bookings;
        this.stays = stays;
        this.catalog = catalog;
    }

    @GetMapping("/guest/bookings")
    String bookings(Principal principal, Model model) {
        model.addAttribute("bookings", bookings.ownBookings(accounts.requireActive(principal.getName()).id()));
        return "guest-bookings";
    }

    @GetMapping("/guest/stays")
    String stays(Principal principal, Model model) {
        model.addAttribute("stays", stays.history(accounts.requireActive(principal.getName()).id()));
        return "stays";
    }

    @GetMapping("/guest/bookings/new")
    String confirm(@RequestParam @Size(max = 12) String roomNumber, @RequestParam LocalDate checkIn,
                   @RequestParam LocalDate checkOut, @RequestParam @Min(1) @Max(32767) int guestCount, Model model) {
        var offer = catalog.available(new CatalogService.Search(checkIn, checkOut, guestCount)).stream()
                .filter(room -> room.number().equals(roomNumber)).findFirst()
                .orElseThrow(() -> HotelException.conflict("Номер больше не доступен. Выполните поиск заново."));
        model.addAttribute("offer", offer);
        model.addAttribute("booking", new CreateBooking(roomNumber, checkIn, checkOut, guestCount, UUID.randomUUID()));
        return "guest-confirm";
    }

    @PostMapping("/guest/bookings")
    String create(@Valid @ModelAttribute CreateBooking booking, Principal principal, RedirectAttributes redirect) {
        var result = bookings.create(accounts.requireActive(principal.getName()).id(), booking);
        redirect.addFlashAttribute("notice", "Бронь " + result.booking().reference() + " подтверждена.");
        return "redirect:/guest/bookings";
    }
}
