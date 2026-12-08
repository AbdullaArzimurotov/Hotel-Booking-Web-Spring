package ru.hotel.web;

import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.account.AccountService;
import ru.hotel.account.AccountService.AccountChange;
import ru.hotel.account.AccountService.Registration;
import ru.hotel.catalog.CatalogService;
import ru.hotel.catalog.CatalogService.AmenityForm;
import ru.hotel.catalog.CatalogService.TypeForm;

@Controller
class AdminController {
    private final AccountService accounts;
    private final CatalogService catalog;

    AdminController(AccountService accounts, CatalogService catalog) {
        this.accounts = accounts;
        this.catalog = catalog;
    }

    @GetMapping("/admin/users")
    String users(Model model) {
        model.addAttribute("accounts", accounts.all());
        model.addAttribute("roles", accounts.roles());
        return "admin-users";
    }

    @PostMapping("/admin/users")
    String create(@Valid @ModelAttribute Registration form, @RequestParam String role, RedirectAttributes redirect) {
        accounts.create(form, role);
        redirect.addFlashAttribute("notice", "Учетная запись создана.");
        return "redirect:/admin/users";
    }

    @PostMapping("/admin/users/{id}")
    String edit(@PathVariable long id, @Valid @ModelAttribute AccountChange form, RedirectAttributes redirect) {
        accounts.update(id, form);
        redirect.addFlashAttribute("notice", "Параметры учетной записи сохранены.");
        return "redirect:/admin/users";
    }

    @GetMapping("/admin/room-types")
    String types(Model model) {
        model.addAttribute("types", catalog.types());
        model.addAttribute("amenities", catalog.amenities());
        return "admin-types";
    }

    @PostMapping("/admin/room-types")
    String saveType(@RequestParam(required = false) Long id, @Valid @ModelAttribute TypeForm form,
                    RedirectAttributes redirect) {
        catalog.saveType(id, form);
        redirect.addFlashAttribute("notice", "Тип номера сохранен.");
        return "redirect:/admin/room-types";
    }

    @GetMapping("/admin/amenities")
    String amenities(Model model) {
        model.addAttribute("amenities", catalog.amenities());
        return "admin-amenities";
    }

    @PostMapping("/admin/amenities")
    String saveAmenity(@RequestParam(required = false) Long id, @Valid @ModelAttribute AmenityForm form,
                       RedirectAttributes redirect) {
        catalog.saveAmenity(id, form);
        redirect.addFlashAttribute("notice", "Удобство сохранено.");
        return "redirect:/admin/amenities";
    }
}
