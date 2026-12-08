package ru.hotel.report;

import static ru.hotel.web.HotelException.invalid;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import ru.hotel.catalog.CatalogService;

/** Расчет показателей и экспорт снимка в Excel. */
@Service
public class ReportService {
    private static final String[] HEADERS = {"Дата", "Номеро-ночи фонда", "Занятые ночи", "Загрузка",
            "Начислено, руб.", "Предварительно, руб."};

    private final JdbcClient jdbc;
    private final CatalogService catalog;

    public ReportService(JdbcClient jdbc, CatalogService catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    public record Day(LocalDate day, long roomNights, long occupiedNights, BigDecimal occupancyPercent,
                      BigDecimal finalizedRevenueRub, BigDecimal provisionalAmountRub) { }

    public record Report(UUID token, LocalDate from, LocalDate to, List<Day> days, Day total) { }

    public Report read(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || to.isAfter(catalog.today())) {
            throw invalid("Выберите начальную и конечную дату, не позднее сегодняшней.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= 3660) {
            throw invalid("Выберите период не более 3660 дней.");
        }
        List<Day> days = jdbc.sql("select * from hotel_report(?, ?)").params(from, to.plusDays(1))
                .query(Day.class).list();
        long capacity = days.stream().mapToLong(Day::roomNights).sum();
        long occupied = days.stream().mapToLong(Day::occupiedNights).sum();
        BigDecimal share = capacity == 0 ? null : BigDecimal.valueOf(occupied).movePointRight(2)
                .divide(BigDecimal.valueOf(capacity), 2, RoundingMode.HALF_UP);
        BigDecimal revenue = days.stream().map(Day::finalizedRevenueRub).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal provisional = days.stream().map(Day::provisionalAmountRub).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Report(UUID.randomUUID(), from, to, days, new Day(null, capacity, occupied, share, revenue, provisional));
    }

    public byte[] spreadsheet(Report report) {
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Загрузка и выручка");
            sheet.createRow(0).createCell(0).setCellValue("Период с " + report.from() + " по " + report.to());
            var font = book.createFont();
            font.setBold(true);
            var heading = book.createCellStyle();
            heading.setFont(font);
            var date = book.createCellStyle();
            date.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy"));
            var percent = book.createCellStyle();
            percent.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("0.00%"));
            var money = book.createCellStyle();
            money.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("#,##0.00"));
            Row header = sheet.createRow(2);
            for (int i = 0; i < HEADERS.length; i++) {
                var cell = header.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(heading);
                sheet.setColumnWidth(i, (i == 0 ? 14 : 26) * 256);
            }
            int index = 3;
            for (Day day : report.days()) {
                writeDay(sheet.createRow(index++), day, date, percent, money);
            }
            writeDay(sheet.createRow(index), report.total(), date, percent, money);
            sheet.createFreezePane(0, 3);
            book.write(bytes);
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void writeDay(Row row, Day day, CellStyle date, CellStyle percent, CellStyle money) {
        var label = row.createCell(0);
        if (day.day() == null) {
            label.setCellValue("Итого");
        } else {
            label.setCellValue(day.day());
            label.setCellStyle(date);
        }
        row.createCell(1).setCellValue(day.roomNights());
        row.createCell(2).setCellValue(day.occupiedNights());
        var share = row.createCell(3);
        if (day.occupancyPercent() == null) {
            share.setCellValue("Не рассчитывается");
        } else {
            share.setCellValue(day.occupancyPercent().movePointLeft(2).doubleValue());
            share.setCellStyle(percent);
        }
        var revenue = row.createCell(4);
        revenue.setCellValue(day.finalizedRevenueRub().doubleValue());
        revenue.setCellStyle(money);
        var provisional = row.createCell(5);
        provisional.setCellValue(day.provisionalAmountRub().doubleValue());
        provisional.setCellStyle(money);
    }
}
