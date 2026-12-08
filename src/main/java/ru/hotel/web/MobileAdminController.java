package ru.hotel.web;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.mobile.MobileAdminClient;
import ru.hotel.mobile.MobileAdminClient.Section;

@Controller
class MobileAdminController {
    private static final String TOKEN = "hotelAndroidAdminToken";
    private final MobileAdminClient mobile;

    MobileAdminController(MobileAdminClient mobile) {
        this.mobile = mobile;
    }

    @GetMapping("/admin/mobile")
    String dashboard(@RequestParam(defaultValue = "BOOKINGS") Section section,
                     @RequestParam(defaultValue = "") @Size(max = 120) String q,
                     @RequestParam(defaultValue = "0") int offset,
                     HttpSession session, Model model) {
        String token = (String) session.getAttribute(TOKEN);
        if (token == null) {
            return "mobile-admin-login";
        }
        try {
            var page = mobile.page(section, q, Math.max(offset, 0), token);
            model.addAttribute("sections", Section.values());
            model.addAttribute("section", section);
            model.addAttribute("query", q);
            model.addAttribute("rows", page.path("items"));
            model.addAttribute("offset", page.path("offset").asInt());
            model.addAttribute("total", page.path("total").asInt());
            return "mobile-admin";
        } catch (HotelException failure) {
            if (failure.status() != HttpStatus.UNAUTHORIZED && failure.status() != HttpStatus.FORBIDDEN) {
                throw failure;
            }
            session.removeAttribute(TOKEN);
            model.addAttribute("connectionError", "Сеанс Android завершен. Войдите снова.");
            return "mobile-admin-login";
        }
    }

    @PostMapping("/admin/mobile/connect")
    String connect(@RequestParam @Email @NotBlank String email,
                   @RequestParam @NotBlank @Size(max = 128) String password,
                   HttpSession session, Model model) {
        try {
            session.setAttribute(TOKEN, mobile.signIn(email, password));
            return "redirect:/admin/mobile";
        } catch (HotelException failure) {
            model.addAttribute("connectionError", failure.getMessage());
            return "mobile-admin-login";
        }
    }

    @PostMapping("/admin/mobile/disconnect")
    String disconnect(HttpSession session) {
        session.removeAttribute(TOKEN);
        return "redirect:/admin/mobile";
    }

    @PostMapping("/admin/mobile/bookings/{id}/cancel")
    String cancel(@PathVariable UUID id, HttpSession session, RedirectAttributes redirect) {
        return update(Section.BOOKINGS, session, redirect, token -> mobile.cancel(id, token));
    }

    @PostMapping("/admin/mobile/rooms/{id}")
    String room(@PathVariable UUID id, @RequestParam @NotBlank @Size(max = 32) String number,
                @RequestParam boolean active, HttpSession session, RedirectAttributes redirect) {
        return update(Section.ROOMS, session, redirect, token -> mobile.updateRoom(id, number, active, token));
    }

    @PostMapping("/admin/mobile/services/{hotel}/{id}")
    String service(@PathVariable UUID hotel, @PathVariable UUID id, @RequestParam BigDecimal price,
                   @RequestParam boolean active, HttpSession session, RedirectAttributes redirect) {
        long amount;
        try {
            amount = price.movePointRight(2).longValueExact();
        } catch (ArithmeticException error) {
            throw HotelException.invalid("Введите положительную цену с точностью до двух знаков.");
        }
        if (amount < 0 || amount > 999_999_999_999L) {
            throw HotelException.invalid("Введите цену в допустимом диапазоне.");
        }
        return update(Section.SERVICES, session, redirect, token -> mobile.updateService(hotel, id, amount, active, token));
    }

    private String update(Section section, HttpSession session, RedirectAttributes redirect,
                          java.util.function.Consumer<String> action) {
        String token = (String) session.getAttribute(TOKEN);
        if (token != null) {
            try {
                action.accept(token);
                redirect.addFlashAttribute("notice", "Изменение сохранено в базе мобильного приложения.");
            } catch (HotelException failure) {
                if (failure.status() == HttpStatus.UNAUTHORIZED || failure.status() == HttpStatus.FORBIDDEN) {
                    session.removeAttribute(TOKEN);
                } else {
                    throw failure;
                }
            }
        }
        redirect.addAttribute("section", section);
        return "redirect:/admin/mobile";
    }
}
