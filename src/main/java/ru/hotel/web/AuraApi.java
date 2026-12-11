package ru.hotel.web;

import static ru.hotel.web.HotelException.invalid;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.hotel.account.Account;
import ru.hotel.account.AccountService;
import ru.hotel.account.AccountService.Registration;
import ru.hotel.account.MobileSessions;
import ru.hotel.account.SignupService;
import ru.hotel.booking.BookingService;
import ru.hotel.booking.StayService;
import ru.hotel.catalog.AuraCatalog;
import ru.hotel.catalog.CatalogService;

@RestController
@RequestMapping("/api/mobile/v1")
class AuraApi {
    private final AccountService accounts;
    private final MobileSessions sessions;
    private final SignupService signup;
    private final AuraCatalog catalog;
    private final BookingService bookings;
    private final StayService stays;

    AuraApi(AccountService accounts, MobileSessions sessions, SignupService signup,
            AuraCatalog catalog, BookingService bookings, StayService stays) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.signup = signup;
        this.catalog = catalog;
        this.bookings = bookings;
        this.stays = stays;
    }

    record Credentials(@NotBlank @Size(max = 254) String login, @NotBlank @Size(max = 72) String password) { }

    record Identity(@NotBlank @Size(max = 160) String fullName,
                    @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{2,31}") String username) { }

    record Profile(long id, String fullName, String email, String role) {
        static Profile from(Account account) {
            return new Profile(account.id(), account.fullName(), account.email(), account.role());
        }
    }

    record Search(@NotNull LocalDate checkIn, @NotNull LocalDate checkOut,
                  @Min(1) @Max(32767) int guestCount, boolean wifi,
                  @Size(max = 30) String type, @DecimalMin("0") BigDecimal maxPrice) { }

    record Transfer(@NotBlank @Size(max = 120) String airport,
                    @NotBlank @Size(max = 24) String flight, @NotNull LocalDateTime pickupAt) { }

    record Order(@NotBlank @Size(max = 12) String roomNumber, @NotNull LocalDate checkIn,
                 @NotNull LocalDate checkOut, @Min(1) @Max(32767) int guestCount,
                 @NotNull UUID requestKey, boolean breakfast, @Valid Transfer transfer,
                 @NotBlank @Pattern(regexp = "PAY_AT_HOTEL|ONLINE_DEMO") String paymentMethod,
                 @NotNull @DecimalMin("0") BigDecimal expectedTotal, @Size(max=50) List<@NotBlank @Size(max=30) String> extraCodes) { }

    @GetMapping("/health")
    Map<String, Object> health() {
        return Map.of("status", "ok", "today", catalog.today());
    }

    @PostMapping("/auth/login")
    Map<String, String> login(@Valid @RequestBody Credentials form) {
        return Map.of("token", sessions.login(form.login(), form.password()));
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestHeader("Authorization") String authorization) {
        sessions.logout(authorization);
    }

    @PostMapping("/auth/identity")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void identity(@Valid @RequestBody Identity identity) {
        accounts.requireAvailableLogin(identity.username());
    }

    @PostMapping("/auth/registration")
    @ResponseStatus(HttpStatus.ACCEPTED)
    SignupService.Pending register(@Valid @RequestBody Registration form) {
        return signup.begin(form);
    }

    @PostMapping("/auth/confirmation")
    @ResponseStatus(HttpStatus.CREATED)
    void confirm(@Valid @RequestBody SignupService.Confirmation confirmation) {
        signup.confirm(confirmation);
    }

    @GetMapping("/profile")
    Profile profile(Principal principal) {
        return Profile.from(accounts.requireActive(principal.getName()));
    }

    @GetMapping("/rooms")
    List<AuraCatalog.Room> rooms(@Valid @ModelAttribute Search search) {
        return catalog.available(new CatalogService.Search(search.checkIn(), search.checkOut(), search.guestCount()),
                search.wifi(), search.type(), search.maxPrice());
    }

    @GetMapping("/services")
    List<AuraCatalog.Extra> services() {
        return catalog.extras(true);
    }

    @PostMapping("/bookings")
    BookingService.BookingInfo book(Principal principal, @Valid @RequestBody Order order) {
        long guest = profile(principal).id();
        Transfer transfer = order.transfer();
        if (transfer != null && (transfer.pickupAt().toLocalDate().isBefore(order.checkIn().minusDays(1))
                || transfer.pickupAt().toLocalDate().isAfter(order.checkOut()))) {
            throw invalid("Укажите местное время трансфера рядом с датами проживания.");
        }
        var options = new BookingService.Options(order.breakfast(), order.paymentMethod(),
                transfer == null ? null : transfer.airport().strip(),
                transfer == null ? null : transfer.flight().strip(),
                transfer == null ? null : transfer.pickupAt(), order.expectedTotal(), order.extraCodes());
        var created = bookings.create(guest, new BookingService.CreateBooking(order.roomNumber(),
                order.checkIn(), order.checkOut(), order.guestCount(), order.requestKey()), options);
        return bookings.ownInfo(guest, created.booking().id());
    }

    @GetMapping("/bookings")
    List<BookingService.Booking> history(Principal principal) {
        return bookings.ownBookings(profile(principal).id());
    }

    @GetMapping("/bookings/{id}")
    BookingService.BookingInfo booking(Principal principal, @PathVariable long id) {
        return bookings.ownInfo(profile(principal).id(), id);
    }

    @PostMapping("/bookings/{id}/cancel")
    BookingService.Booking cancel(Principal principal, @PathVariable long id) {
        long guest = profile(principal).id();
        bookings.ownBooking(guest, id);
        stays.cancel(id);
        return bookings.ownBooking(guest, id);
    }

    @GetMapping("/stays")
    List<StayService.Stay> stays(Principal principal) {
        return stays.history(profile(principal).id());
    }

    @GetMapping("/admin/summary")
    Map<String, Object> overview() {
        return Map.of("bookings", bookings.all().size(), "rooms", catalog.inventoryCount(), "services", catalog.extras(false));
    }
}
