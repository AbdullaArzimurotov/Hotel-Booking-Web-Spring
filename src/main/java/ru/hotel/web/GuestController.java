package ru.hotel.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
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
import ru.hotel.catalog.AuraCatalog;

@Controller
class GuestController {
    private final AccountService accounts;
    private final BookingService bookings;
    private final StayService stays;
    private final CatalogService catalog;
    private final AuraCatalog aura;
    private final GuestExperience experience;

    GuestController(AccountService accounts, BookingService bookings, StayService stays, CatalogService catalog,
                    AuraCatalog aura, GuestExperience experience) {
        this.accounts = accounts;
        this.bookings = bookings;
        this.stays = stays;
        this.catalog = catalog;
        this.aura = aura;
        this.experience = experience;
    }

    @GetMapping("/guest/bookings")
    String bookings(Principal principal, Model model) {
        model.addAttribute("bookings", bookings.ownBookings(accounts.requireActive(principal.getName()).id()));
        return "guest-bookings";
    }

    @GetMapping("/guest/stays")
    String stays(Principal principal, Model model) {
        long guest = accounts.requireActive(principal.getName()).id();
        model.addAttribute("stays", stays.history(guest));
        model.addAttribute("reviewed", experience.reviewedStays(guest));
        return "stays";
    }

    @GetMapping("/guest/bookings/new")
    String confirm(@RequestParam @Size(max = 12) String roomNumber, @RequestParam LocalDate checkIn,
                   @RequestParam LocalDate checkOut, @RequestParam @Min(1) @Max(32767) int guestCount, Model model) {
        var offer = catalog.available(new CatalogService.Search(checkIn, checkOut, guestCount)).stream()
                .filter(room -> room.number().equals(roomNumber)).findFirst()
                .orElseThrow(() -> HotelException.conflict("Номер больше не доступен. Выполните поиск заново."));
        model.addAttribute("offer", offer);
        model.addAttribute("additionalServices", aura.extras(true).stream()
                .filter(item -> !List.of("BREAKFAST", "TRANSFER").contains(item.code())).toList());
        model.addAttribute("breakfast", aura.extras(true).stream().filter(item -> item.code().equals("BREAKFAST"))
                .findFirst().orElse(null));
        model.addAttribute("transfer", aura.extras(true).stream().filter(item -> item.code().equals("TRANSFER"))
                .findFirst().orElse(null));
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        model.addAttribute("nights", nights);
        model.addAttribute("baseTotal", offer.nightlyPrice().multiply(BigDecimal.valueOf(nights)));
        model.addAttribute("booking", new CreateBooking(roomNumber, checkIn, checkOut, guestCount, UUID.randomUUID()));
        return "guest-confirm";
    }

    @PostMapping("/guest/bookings")
    String create(@Valid @ModelAttribute CreateBooking booking, @RequestParam(required = false) boolean breakfast,
                  @RequestParam(required = false) boolean transfer,
                  @RequestParam(defaultValue = "PAY_AT_HOTEL") String paymentMethod,
                  @RequestParam(required = false) @Size(max = 120) String airport,
                  @RequestParam(required = false) @Size(max = 24) String flight,
                  @RequestParam(required = false) LocalDateTime pickupAt,
                  @RequestParam(required = false) BigDecimal expectedTotal,
                  @RequestParam(required = false) @Size(max = 50) List<String> extraCodes,
                  Principal principal, RedirectAttributes redirect) {
        if (!List.of("PAY_AT_HOTEL", "ONLINE_DEMO").contains(paymentMethod)) {
            throw HotelException.invalid("Выберите доступный способ оплаты.");
        }
        if (transfer && (airport == null || airport.isBlank() || flight == null || flight.isBlank() || pickupAt == null
                || pickupAt.toLocalDate().isBefore(catalog.today()))) {
            throw HotelException.invalid("Для трансфера укажите аэропорт, рейс и время встречи.");
        }
        var result = bookings.create(accounts.requireActive(principal.getName()).id(), booking,
                new BookingService.Options(breakfast, paymentMethod, transfer ? airport.strip() : null,
                        transfer ? flight.strip() : null, transfer ? pickupAt : null, expectedTotal, extraCodes));
        redirect.addFlashAttribute("notice", "Бронь " + result.booking().reference() + " подтверждена.");
        return "redirect:/guest/bookings";
    }

    @PostMapping("/guest/bookings/{id}/cancel")
    String cancel(@PathVariable long id, Principal principal, RedirectAttributes redirect) {
        bookings.ownBooking(accounts.requireActive(principal.getName()).id(), id);
        stays.cancel(id);
        redirect.addFlashAttribute("notice", "Бронирование отменено.");
        return "redirect:/guest/bookings";
    }
}
