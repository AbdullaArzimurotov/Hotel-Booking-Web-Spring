package ru.hotel.web;

import java.io.IOException;
import java.security.Principal;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import ru.hotel.account.AccountService;
import ru.hotel.booking.BookingService;

@Controller
class BookingDocumentController {
    private final BookingDocuments documents;
    private final GuestExperience experience;
    private final BookingService bookings;
    private final AccountService accounts;

    BookingDocumentController(BookingDocuments documents, GuestExperience experience, BookingService bookings,
                              AccountService accounts) {
        this.documents = documents;
        this.experience = experience;
        this.bookings = bookings;
        this.accounts = accounts;
    }

    @GetMapping("/guest/bookings/{id}/confirmation.pdf")
    ResponseEntity<byte[]> guest(@PathVariable long id, Principal principal) throws IOException {
        var info = bookings.ownInfo(accounts.requireActive(principal.getName()).id(), id);
        return download(styled(info), "pdf", "application/pdf");
    }

    @GetMapping("/reception/bookings/{id}/documents/{format:pdf|xlsx|docx}")
    ResponseEntity<byte[]> export(@PathVariable long id, @PathVariable String format) throws IOException {
        var data = styled(bookings.receptionInfo(id));
        return switch (format) {
            case "xlsx" -> download(data, format, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "docx" -> download(data, format, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            default -> download(data, format, "application/pdf");
        };
    }

    @GetMapping("/reception/bookings/{id}/documents/print")
    String print(@PathVariable long id, Model model) {
        model.addAttribute("document", styled(bookings.receptionInfo(id)));
        return "booking-invoice";
    }

    private BookingDocuments.Document styled(BookingService.BookingInfo info) {
        return documents.document(info, experience.payments(info.booking().id()));
    }

    private ResponseEntity<byte[]> download(BookingDocuments.Document data, String extension, String media)
            throws IOException {
        byte[] body = switch (extension) {
            case "xlsx" -> documents.excel(data);
            case "docx" -> documents.word(data);
            default -> documents.pdf(data);
        };
        String reference = data.reference().replaceAll("[^A-Za-z0-9_-]", "_");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("aura-" + reference + "." + extension).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }
}
