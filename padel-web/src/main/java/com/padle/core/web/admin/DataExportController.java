package com.padle.core.web.admin;

import com.padle.core.application.results.AdminXlsxExport;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Controller
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class DataExportController {
    private static final Logger log = LoggerFactory.getLogger(DataExportController.class);
    private static final DateTimeFormatter FILE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm");

    private final AdminXlsxExport export;

    public DataExportController(AdminXlsxExport export) {
        this.export = export;
    }

    @GetMapping("/admin/export")
    public void exportAllData(HttpServletResponse response) throws IOException {
        String timestamp = LocalDateTime.now().format(FILE_TIMESTAMP);
        String filename = "padel_db_export_" + timestamp + ".xlsx";

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        export.write(timestamp, response.getOutputStream());
        response.flushBuffer();
        log.info("Экспорт данных завершён: {}", filename);
    }
}
