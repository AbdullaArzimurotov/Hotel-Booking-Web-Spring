package ru.hotel.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice(annotations = Controller.class)
class WebLayout {
    @ModelAttribute("fullWidth")
    boolean fullWidth(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.equals("/") || path.equals("/rooms") || path.startsWith("/rooms/");
    }

    @ModelAttribute("webStaff")
    boolean webStaff(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.startsWith("/reception/") || path.startsWith("/cleaning/")
                || path.startsWith("/admin/") || path.startsWith("/management/")
                || path.startsWith("/support") && request.isUserInRole("RECEPTIONIST");
    }

    @ModelAttribute("webRole")
    String role(HttpServletRequest request) {
        if (request.isUserInRole("CLEANER")) {
            return "role-maid";
        }
        if (request.isUserInRole("RECEPTIONIST") || request.isUserInRole("ADMIN")) {
            return "role-admin";
        }
        return "";
    }
}
