package ru.hotel.web;

import jakarta.servlet.http.HttpSession;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.hotel.account.AccountService;
import ru.hotel.booking.CleaningService;
import ru.hotel.catalog.CatalogService;
import ru.hotel.report.ReportService;
import ru.hotel.report.ReportService.Report;

@Controller
class StaffController {
    private static final String REPORT_SNAPSHOT = "hotelReportSnapshot";
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AccountService accounts;
    private final CatalogService catalog;
    private final CleaningService cleaning;
    private final ReportService reports;

    StaffController(AccountService accounts, CatalogService catalog, CleaningService cleaning, ReportService reports) {
        this.accounts = accounts;
        this.catalog = catalog;
        this.cleaning = cleaning;
        this.reports = reports;
    }

    @GetMapping("/cleaning/tasks")
    String cleaning(Principal principal, Model model) {
        model.addAttribute("tasks", cleaning.pending());
        model.addAttribute("completed", cleaning.completedBy(accounts.requireActive(principal.getName()).id()));
        return "cleaning";
    }

    @PostMapping("/cleaning/tasks/{id}/complete")
    String complete(@PathVariable long id, Principal principal, RedirectAttributes redirect) {
        cleaning.complete(id, accounts.requireActive(principal.getName()).id());
        redirect.addFlashAttribute("notice", "Уборка завершена.");
        return "redirect:/cleaning/tasks";
    }

    @GetMapping("/management/report")
    String report(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                  HttpSession session, Model model) {
        LocalDate today = catalog.today();
        LocalDate start = from == null ? today.minusDays(6) : from;
        LocalDate end = to == null ? today : to;
        Report result = reports.read(start, end);
        session.setAttribute(REPORT_SNAPSHOT, result);
        model.addAttribute("report", result);
        model.addAttribute("today", today);
        return "report";
    }

    @GetMapping("/management/report.xlsx")
    ResponseEntity<byte[]> export(@RequestParam UUID snapshot, HttpSession session) {
        if (!(session.getAttribute(REPORT_SNAPSHOT) instanceof Report report) || !report.token().equals(snapshot)) {
            throw HotelException.missing("Сформируйте отчет и скачайте его с текущей страницы.");
        }
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=hotel-report-" + report.to() + ".xlsx")
                .body(reports.spreadsheet(report));
    }
}
