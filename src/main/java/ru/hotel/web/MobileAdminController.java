package ru.hotel.web;

import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.catalog.AuraCatalog;

@Controller
class MobileAdminController {
    private final AuraCatalog catalog;

    MobileAdminController(AuraCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/admin/mobile")
    String dashboard(Model model) {
        model.addAttribute("services", catalog.extras(false));
        return "aura-services";
    }

    @PostMapping("/admin/mobile/services/{code}")
    String service(@PathVariable String code, @Valid @ModelAttribute AuraCatalog.ExtraEdit form,
                   RedirectAttributes redirect) {
        catalog.edit(code, form);
        redirect.addFlashAttribute("notice", "Услуга сохранена для сайта и мобильного приложения.");
        return "redirect:/admin/mobile";
    }
}
