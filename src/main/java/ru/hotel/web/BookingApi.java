package ru.hotel.web;

import jakarta.validation.Valid;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.hotel.account.AccountService;
import ru.hotel.booking.BookingService;
import ru.hotel.booking.BookingService.Booking;
import ru.hotel.booking.BookingService.CreateBooking;
import ru.hotel.catalog.CatalogService;
import ru.hotel.catalog.CatalogService.AvailableRoom;
import ru.hotel.catalog.CatalogService.Search;

/** JSON-интерфейс поиска и бронирования для пользователей гостиницы. */
@RestController
@RequestMapping("/api/v1")
class BookingApi {
    private final CatalogService catalog;
    private final BookingService bookings;
    private final AccountService accounts;

    BookingApi(CatalogService catalog, BookingService bookings, AccountService accounts) {
        this.catalog = catalog;
        this.bookings = bookings;
        this.accounts = accounts;
    }

    @GetMapping("/rooms/availability")
    List<AvailableRoom> availability(@Valid @ModelAttribute Search search) {
        return catalog.available(search);
    }

    @PostMapping("/bookings")
    ResponseEntity<Booking> book(@Valid @RequestBody CreateBooking form, Principal principal) {
        var result = bookings.create(guest(principal), form);
        return result.replayed() ? ResponseEntity.ok(result.booking())
                : ResponseEntity.created(URI.create("/api/v1/bookings/" + result.booking().id()))
                        .body(result.booking());
    }

    @GetMapping("/bookings")
    List<Booking> history(Principal principal) {
        return bookings.ownBookings(guest(principal));
    }

    @GetMapping("/bookings/{id}")
    Booking detail(@PathVariable long id, Principal principal) {
        return bookings.ownBooking(guest(principal), id);
    }

    private long guest(Principal principal) {
        return accounts.requireActive(principal.getName()).id();
    }
}
