package com.padle.core.padelcoreservice.controller.test;

import com.padle.core.application.results.AdminXlsxExportSource;
import com.padle.core.application.results.AdminXlsxExportSource.BooleanValue;
import com.padle.core.application.results.AdminXlsxExportSource.CellValue;
import com.padle.core.application.results.AdminXlsxExportSource.Dataset;
import com.padle.core.application.results.AdminXlsxExportSource.DateValue;
import com.padle.core.application.results.AdminXlsxExportSource.NumberValue;
import com.padle.core.application.results.AdminXlsxExportSource.ReadFailure;
import com.padle.core.application.results.AdminXlsxExportSource.TextValue;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Slf4j
@Controller
@RequestMapping("/admin/export")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class DataExportController {

    private static final List<SheetDefinition> DATA_SHEETS = List.of(
            new SheetDefinition(Dataset.CLUBS, "Clubes"),
            new SheetDefinition(Dataset.ADMINISTRATORS, "Administradores",
                    List.of("ID", "Email", "Nombre", "Apellido", "Teléfono", "Rol",
                            "Activo", "Último Login", "Creado", "Actualizado")),
            new SheetDefinition(Dataset.PLAYERS, "Jugadores"),
            new SheetDefinition(Dataset.TOURNAMENTS, "Torneos"),
            new SheetDefinition(Dataset.REGISTRATIONS, "Registros"),
            new SheetDefinition(Dataset.PAYMENTS, "Pagos"),
            new SheetDefinition(Dataset.RANKING, "Ranking"),
            new SheetDefinition(Dataset.PASSWORD_RESET_TOKENS, "Tokens_Reset"),
            new SheetDefinition(Dataset.KING_OF_COURT_TOURNAMENTS, "KingOfCourt_Torneos"),
            new SheetDefinition(Dataset.KING_OF_COURT_ROUNDS, "KingOfCourt_Rondas"),
            new SheetDefinition(Dataset.KING_OF_COURT_COURTS, "KingOfCourt_Cortes"),
            new SheetDefinition(Dataset.KING_OF_COURT_COURT_PLAYERS, "KingOfCourt_CourtPlayers"),
            new SheetDefinition(Dataset.KING_OF_COURT_COURT_TEAMS, "KingOfCourt_CourtTeams"),
            new SheetDefinition(Dataset.KING_OF_COURT_RESULTS, "KingOfCourt_Resultados"),
            new SheetDefinition(Dataset.KING_OF_COURT_STATS, "KingOfCourt_Stats"),
            new SheetDefinition(Dataset.AMERICANO_ROUNDS, "Americano_Rondas"),
            new SheetDefinition(Dataset.AMERICANO_PLAYERS, "Americano_Jugadores"),
            new SheetDefinition(Dataset.AMERICANO_MATCHES, "Americano_Matches"),
            new SheetDefinition(Dataset.AMERICANO_TEAMS, "Americano_Equipos"));

    private final AdminXlsxExportSource exportSource;

    private record SheetDefinition(Dataset dataset, String name, List<String> headers) {
        private SheetDefinition(Dataset dataset, String name) {
            this(dataset, name, List.of());
        }
    }

    private record SheetStyles(CellStyle header, CellStyle data, CellStyle date) {}

    @GetMapping
    @Transactional(readOnly = true)
    public void exportAllData(HttpServletResponse response) throws IOException {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm"));
        String filename = "padel_db_export_" + timestamp + ".xlsx";

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");

        try (Workbook workbook = new XSSFWorkbook()) {
            var styles = new SheetStyles(createHeaderStyle(workbook), createDataStyle(workbook),
                    createDateStyle(workbook));
            for (SheetDefinition definition : DATA_SHEETS) {
                addSheet(workbook, definition, styles);
            }
            addInfoSheet(workbook, timestamp, styles.header(), styles.data());

            workbook.write(response.getOutputStream());
            response.flushBuffer();
            log.info("Экспорт данных завершён: {}", filename);
        }
    }

    private void addSheet(Workbook workbook, SheetDefinition definition, SheetStyles styles) {
        String sheetName = definition.name();
        try {
            var data = exportSource.read(definition.dataset());
            Sheet sheet = workbook.createSheet(sanitizeSheetName(sheetName));
            if (data.rows().isEmpty() && definition.headers().isEmpty()) {
                sheet.createRow(0).createCell(0).setCellValue("Sin datos");
                log.info("Лист {} пуст", sheetName);
                return;
            }

            List<String> headers = definition.headers().isEmpty()
                    ? data.columns().stream().map(this::beautifyColumnName).toList()
                    : definition.headers();
            writeHeaders(sheet, headers, styles.header());
            for (int rowIndex = 0; rowIndex < data.rows().size(); rowIndex++) {
                writeRow(sheet.createRow(rowIndex + 1), data.rows().get(rowIndex), styles);
            }
            if (!data.rows().isEmpty()) {
                sheet.setAutoFilter(new CellRangeAddress(0, data.rows().size(), 0, headers.size() - 1));
            }
            sheet.createFreezePane(0, 1);
            autoSizeColumns(sheet, headers.size());
            log.info("Лист {} содержит {} строк", sheetName, data.rows().size());
        } catch (ReadFailure | IllegalArgumentException | IllegalStateException failure) {
            log.warn("Ошибка формирования листа {}: {}", sheetName, failure.getMessage());
            addErrorSheet(workbook, sheetName, failure.getMessage(), styles.header(), styles.data());
        }
    }

    private void writeHeaders(Sheet sheet, List<String> headers, CellStyle style) {
        Row row = sheet.createRow(0);
        for (int column = 0; column < headers.size(); column++) {
            Cell cell = row.createCell(column);
            cell.setCellValue(headers.get(column));
            cell.setCellStyle(style);
        }
    }

    private void writeRow(Row row, List<CellValue> values, SheetStyles styles) {
        for (int column = 0; column < values.size(); column++) {
            setCellValue(row.createCell(column), values.get(column), styles);
        }
    }

    private void setCellValue(Cell cell, CellValue value, SheetStyles styles) {
        if (value instanceof DateValue date) {
            cell.setCellValue(date.value());
            cell.setCellStyle(styles.date());
        } else if (value instanceof NumberValue number) {
            cell.setCellValue(number.value());
            cell.setCellStyle(styles.data());
        } else if (value instanceof BooleanValue flag) {
            cell.setCellValue(flag.value() ? "Sí" : "No");
            cell.setCellStyle(styles.data());
        } else if (value instanceof TextValue text) {
            String content = text.value();
            if (content.length() > 32767) {
                content = content.substring(0, 32767) + "...";
            }
            cell.setCellValue(content);
            cell.setCellStyle(styles.data());
        } else {
            cell.setCellValue("");
        }
    }

    private void addErrorSheet(Workbook workbook, String name, String error,
                               CellStyle header, CellStyle data) {
        Sheet sheet = workbook.createSheet(sanitizeSheetName(name + "_error"));
        Row r0 = sheet.createRow(0);
        r0.createCell(0).setCellValue("Error");
        r0.getCell(0).setCellStyle(header);
        Row r1 = sheet.createRow(1);
        r1.createCell(0).setCellValue(error);
        r1.getCell(0).setCellStyle(data);
        sheet.autoSizeColumn(0);
    }

    private void addInfoSheet(Workbook workbook, String timestamp,
                              CellStyle header, CellStyle data) {
        Sheet sheet = workbook.createSheet("Info");
        String[][] info = {
                {"Fecha exportación", timestamp},
                {"Aplicación", "Padel Core Service"},
                {"Columnas", "Todos los IDs están reemplazados por nombres"},
                {"Formato fechas", "yyyy-MM-dd HH:mm:ss"}
        };
        for (int i = 0; i < info.length; i++) {
            Row row = sheet.createRow(i);
            Cell c0 = row.createCell(0);
            c0.setCellValue(info[i][0]);
            c0.setCellStyle(header);
            Cell c1 = row.createCell(1);
            c1.setCellValue(info[i][1]);
            c1.setCellStyle(data);
        }
        sheet.autoSizeColumn(0);
        sheet.autoSizeColumn(1);
    }

    private String beautifyColumnName(String snakeCase) {
        // tournament_id → Torneo ID
        // player_name → Jugador Nombre
        // is_active → Activo
        String[] parts = snakeCase.split("_");
        StringBuilder result = new StringBuilder();

        // Специальные префиксы
        Map<String, String> prefixes = Map.of(
                "club", "Club",
                "player", "Jugador",
                "team1", "Equipo1",
                "team2", "Equipo2",
                "winner", "Ganador",
                "loser", "Perdedor"
        );

        for (int i = 0; i < parts.length; i++) {
            if (i > 0) result.append(" ");
            String part = parts[i];

            if (i == 0 && prefixes.containsKey(part)) {
                result.append(prefixes.get(part));
            } else if (part.equals("id")) {
                result.append("ID");
            } else if (part.equals("is")) {
                // is_active → Activo (пропускаем "is")
                continue;
            } else if (part.length() <= 3 && part.equals(part.toUpperCase())) {
                result.append(part);
            } else {
                result.append(part.substring(0, 1).toUpperCase())
                        .append(part.substring(1).toLowerCase());
            }
        }
        return result.toString().trim();
    }

    private void autoSizeColumns(Sheet sheet, int colCount) {
        for (int i = 0; i < colCount; i++) {
            sheet.autoSizeColumn(i, true);
            int width = Math.min(sheet.getColumnWidth(i), 50 * 256);
            sheet.setColumnWidth(i, Math.max(width, 10 * 256));
        }
    }

    private String sanitizeSheetName(String name) {
        String sanitized = name.replaceAll("[\\\\/*\\[\\]:?]", "_");
        return sanitized.length() > 31 ? sanitized.substring(0, 31) : sanitized;
    }

    private CellStyle createHeaderStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        addBorders(style);
        return style;
    }

    private CellStyle createDataStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        addBorders(style);
        return style;
    }

    private CellStyle createDateStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        addBorders(style);
        style.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("yyyy-MM-dd HH:mm:ss"));
        return style;
    }

    private void addBorders(CellStyle style) {
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
    }
}
