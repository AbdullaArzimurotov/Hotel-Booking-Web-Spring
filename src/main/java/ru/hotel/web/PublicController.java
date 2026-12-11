package ru.hotel.web;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import ru.hotel.account.AccountService.Registration;
import ru.hotel.account.SignupService;
import ru.hotel.catalog.CatalogService;

@Controller
class PublicController {
    private final SignupService signup;
    private final CatalogService catalog;
    private final WebCatalog webCatalog;
    private final GuestExperience experience;

    PublicController(SignupService signup, CatalogService catalog, WebCatalog webCatalog, GuestExperience experience) {
        this.signup = signup;
        this.catalog = catalog;
        this.webCatalog = webCatalog;
        this.experience = experience;
    }

    @GetMapping("/")
    String home(Model model) {
        var filters = new WebCatalog.Filters(null, null, null, null, null, null, null, null, null).complete(catalog.today());
        var cards = webCatalog.cards(filters);
        addCatalog(model, filters, cards);
        model.addAttribute("reviews", experience.reviews(true));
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
    String register(@Valid @ModelAttribute Registration registration, BindingResult errors,
                    Principal principal, Model model) {
        if (principal != null) {
            return "redirect:/";
        }
        if (errors.hasErrors()) {
            return "register";
        }
        try {
            model.addAttribute("challengeId", signup.begin(registration).challengeId());
            return "register-confirm";
        } catch (HotelException failure) {
            errors.reject("registration.rejected", failure.getMessage());
            return "register";
        }
    }

    @PostMapping("/register/confirm")
    String confirm(@Valid @ModelAttribute SignupService.Confirmation confirmation, BindingResult errors,
                   Model model) {
        model.addAttribute("challengeId", confirmation.challengeId());
        try {
            if (errors.hasErrors()) {
                throw HotelException.invalid("Введите шесть цифр из письма.");
            }
            signup.confirm(confirmation);
            return "redirect:/login?registered";
        } catch (HotelException failure) {
            model.addAttribute("confirmationError", failure.getMessage());
            return "register-confirm";
        }
    }

    @GetMapping("/rooms")
    String rooms(@ModelAttribute WebCatalog.Filters form, BindingResult errors, Model model) {
        var filters = form.complete(catalog.today());
        List<WebCatalog.Card> cards = List.of();
        try {
            if (errors.hasErrors()) {
                throw HotelException.invalid("Проверьте даты, число гостей и цены.");
            }
            cards = webCatalog.cards(filters);
        } catch (HotelException exception) {
            model.addAttribute("searchError", exception.getMessage());
        }
        addCatalog(model, filters, cards);
        return "rooms";
    }

    @GetMapping("/rooms/{typeId}")
    String room(@PathVariable long typeId, @ModelAttribute WebCatalog.Filters form, Model model) {
        var filters = form.complete(catalog.today());
        var type = catalog.types().stream().filter(item -> item.id() == typeId).findFirst()
                .orElseThrow(() -> HotelException.missing("Категория номера не найдена."));
        var detailSearch = new WebCatalog.Filters(filters.checkIn(), filters.checkOut(), filters.guestCount(),
                type.code(), null, null, null, null, null);
        var card = webCatalog.cards(detailSearch).stream().findFirst().orElseGet(() ->
                webCatalog.cards(new WebCatalog.Filters(catalog.today(), catalog.today().plusDays(1),
                        1, type.code(), null, null, null, null, null)).stream().findFirst()
                        .map(defaultCard -> new WebCatalog.Card(defaultCard.type(), defaultCard.stock(),
                                List.of(), defaultCard.amenities(), defaultCard.image()))
                        .orElseThrow(() -> HotelException.missing("Категория номера не найдена.")));
        model.addAttribute("card", card);
        model.addAttribute("reviews", experience.reviewsForType(typeId));
        model.addAttribute("filters", filters);
        model.addAttribute("today", catalog.today());
        return "room-detail";
    }

    private void addCatalog(Model model, WebCatalog.Filters filters, List<WebCatalog.Card> cards) {
        model.addAttribute("filters", filters);
        model.addAttribute("cards", cards);
        model.addAttribute("types", catalog.types());
        model.addAttribute("amenities", catalog.amenities());
        model.addAttribute("roomCount", catalog.rooms().size());
        model.addAttribute("today", catalog.today());
    }
}
