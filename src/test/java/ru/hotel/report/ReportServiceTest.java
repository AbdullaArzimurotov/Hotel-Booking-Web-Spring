package ru.hotel.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import ru.hotel.catalog.CatalogService;

class ReportServiceTest {
    private final ReportService service = new ReportService(mock(JdbcClient.class), mock(CatalogService.class));

    @Test
    void exportsTheValuesAndDatesFromTheDisplayedSnapshot() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 8);
        var day = new ReportService.Day(date, 6, 2, new BigDecimal("33.33"),
                new BigDecimal("4000.50"), new BigDecimal("2500"));
        var total = new ReportService.Day(null, 6, 2, day.occupancyPercent(),
                day.finalizedRevenueRub(), day.provisionalAmountRub());
        var report = new ReportService.Report(UUID.randomUUID(), date, date, List.of(day), total);

        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.spreadsheet(report)))) {
            var sheet = workbook.getSheetAt(0);
            var row = sheet.getRow(3);
            assertThat(row.getCell(0).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(date);
            assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(6);
            assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(2);
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(0.3333);
            assertThat(row.getCell(4).getNumericCellValue()).isEqualTo(4000.50);
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(2500);
            assertThat(sheet.getRow(4).getCell(0).getStringCellValue()).isEqualTo("Итого");
        }
    }

    @Test
    void displaysUndefinedOccupancyWhenThereAreNoRooms() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 8);
        var total = new ReportService.Day(null, 0, 0, null, BigDecimal.ZERO, BigDecimal.ZERO);
        var report = new ReportService.Report(UUID.randomUUID(), date, date, List.of(), total);

        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.spreadsheet(report)))) {
            assertThat(workbook.getSheetAt(0).getRow(3).getCell(3).getStringCellValue())
                    .isEqualTo("Не рассчитывается");
        }
    }
}
