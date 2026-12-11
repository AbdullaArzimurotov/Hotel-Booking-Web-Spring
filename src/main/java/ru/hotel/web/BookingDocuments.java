package ru.hotel.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import ru.hotel.booking.BookingService.BookingInfo;

@Service
class BookingDocuments {
    record Line(String label, String value) { }
    record Document(String reference, List<Line> lines) { }

    Document document(BookingInfo info, List<GuestExperience.Payment> payments) {
        var booking = info.booking();
        var rows = new ArrayList<>(List.of(
                new Line("Бронирование", booking.reference()),
                new Line("Гость", booking.guestName()),
                new Line("Номер", booking.roomNumber() + " · " + booking.roomType()),
                new Line("Заезд", booking.checkIn().toString()),
                new Line("Выезд", booking.checkOut().toString()),
                new Line("Гостей", Integer.toString(booking.guestCount())),
                new Line("Статус", status(booking.status())),
                new Line("Тариф за ночь", booking.nightlyPrice() + " RUB"),
                new Line("Способ оплаты", "ONLINE_DEMO".equals(info.paymentMethod())
                        ? "Демонстрационная оплата" : "Оплата в гостинице")));
        for (var extra : info.services()) {
            rows.add(new Line(extra.title(), extra.quantity() + " × " + extra.unitPrice() + " RUB"));
            if (extra.airport() != null) {
                rows.add(new Line("Место и время встречи", extra.airport() + " · " + extra.flight() + " · " + extra.pickupAt()));
            }
        }
        rows.add(new Line("Сумма по бронированию", booking.plannedAmount() + " RUB"));
        for (var payment : payments) {
            rows.add(new Line("Оплата · " + payment.recordedAt().toLocalDate(), payment.amount() + " RUB · "
                    + switch (payment.method()) {
                        case "CARD" -> "Карта";
                        case "TRANSFER" -> "Перевод";
                        default -> "Наличные";
                    }));
        }
        rows.add(new Line("Учтено оплат", payments.stream().map(GuestExperience.Payment::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add) + " RUB"));
        return new Document(booking.reference(), List.copyOf(rows));
    }

    byte[] excel(Document data) throws IOException {
        try (var workbook = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Aura Hotel");
            sheet.setColumnWidth(0, 29 * 256);
            sheet.setColumnWidth(1, 80 * 256);
            int i = 0;
            for (var line : data.lines()) {
                var row = sheet.createRow(i++);
                row.createCell(0).setCellValue(line.label());
                row.createCell(1).setCellValue(line.value());
            }
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    byte[] word(Document data) throws IOException {
        try (var document = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            var heading = document.createParagraph().createRun();
            heading.setBold(true);
            heading.setFontSize(18);
            heading.setText("Aura Hotel · Расчет по бронированию");
            var table = document.createTable(data.lines().size(), 2);
            for (int i = 0; i < data.lines().size(); i++) {
                var line = data.lines().get(i);
                table.getRow(i).getCell(0).setText(line.label());
                table.getRow(i).getCell(1).setText(line.value());
            }
            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    byte[] pdf(Document data) throws IOException {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream();
             var fontSource = BookingDocuments.class.getResourceAsStream("/fonts/DejaVuSans.ttf")) {
            var font = PDType0Font.load(document, fontSource);
            var printable = new ArrayList<String>();
            for (var line : data.lines()) {
                wrap(font, line.label() + ": " + line.value(), printable);
            }
            int position = 0;
            while (position < printable.size()) {
                var page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (var content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 15);
                    content.newLineAtOffset(45, 796);
                    content.showText("Aura Hotel · Подтверждение брони");
                    content.setFont(font, 10);
                    content.setLeading(16);
                    content.newLine();
                    content.newLine();
                    int limit = Math.min(printable.size(), position + 44);
                    while (position < limit) {
                        content.showText(printable.get(position++));
                        content.newLine();
                    }
                    content.endText();
                }
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static void wrap(PDType0Font font, String text, List<String> lines) throws IOException {
        var buffer = new StringBuilder();
        float width = 0;
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            String character = Character.isISOControl(codePoint) ? " " : Character.toString(codePoint);
            float advance;
            try {
                advance = font.getStringWidth(character);
            } catch (IllegalArgumentException ex) {
                character = "?";
                advance = font.getStringWidth(character);
            }
            if (width + advance > 50000 && !buffer.isEmpty()) {
                lines.add(buffer.toString());
                buffer.setLength(0);
                width = 0;
            }
            buffer.append(character);
            width += advance;
        }
        if (!buffer.isEmpty()) {
            lines.add(buffer.toString());
        }
    }

    private static String status(String code) {
        return switch (code) {
            case "CONFIRMED" -> "Подтверждена";
            case "CHECKED_IN" -> "Гость заселен";
            case "COMPLETED" -> "Завершена";
            case "CANCELLED" -> "Отменена";
            default -> code;
        };
    }
}
