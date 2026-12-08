package ru.hotel.web;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.hotel.account.AccountService;
import ru.hotel.account.AccountService.Registration;
import ru.hotel.catalog.CatalogService;

@Controller
class PublicController {
    private final AccountService accounts;
    private final CatalogService catalog;

    PublicController(AccountService accounts, CatalogService catalog) {
        this.accounts = accounts;
        this.catalog = catalog;
    }

    @GetMapping("/")
    String home() {
        return "home";
    }

    @GetMapping("/login")
    String login(Principal principal) {
        return principal == null ? "login" : "redirect:/";
    }

    @GetMapping("/register")
    String register(Principal principal, Model model) {
        model.addAttribute("registration", new Registration("", "", ""));
        return principal == null ? "register" : "redirect:/";
    }

    @PostMapping("/register")
    String register(@Valid @ModelAttribute Registration registration, BindingResult errors, Principal principal) {
        if (principal != null) {
            return "redirect:/";
        }
        if (errors.hasErrors()) {
            return "register";
        }
        try {
            accounts.register(registration);
            return "redirect:/login?registered";
        } catch (HotelException failure) {
            errors.reject("registration.rejected", failure.getMessage());
            return "register";
        }
    }

    @GetMapping("/rooms")
    String rooms(@RequestParam(required = false) LocalDate checkIn,
                 @RequestParam(required = false) LocalDate checkOut,
                 @RequestParam(required = false) Integer guestCount, Model model) {
        LocalDate today = catalog.today();
        model.addAttribute("today", today);
        model.addAttribute("from", checkIn == null ? today : checkIn);
        model.addAttribute("to", checkOut == null ? today.plusDays(1) : checkOut);
        model.addAttribute("guests", guestCount == null ? 1 : guestCount);
        if (checkIn == null && checkOut == null && guestCount == null) {
            return "rooms";
        }
        if (guestCount == null || guestCount < 1 || guestCount > 32767) {
            model.addAttribute("searchError", "Укажите допустимое число гостей.");
            return "rooms";
        }
        try {
            model.addAttribute("results", catalog.available(new CatalogService.Search(checkIn, checkOut, guestCount)));
        } catch (HotelException exception) {
            model.addAttribute("searchError", exception.getMessage());
        }
        return "rooms";
    }
}
