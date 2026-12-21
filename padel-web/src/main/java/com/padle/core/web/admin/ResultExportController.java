package com.padle.core.web.admin;

import com.padle.core.application.results.ResultExport;
import com.padle.core.application.results.ResultExportFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.Principal;
import java.util.Locale;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/admin/tournaments/{id}/results-export")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ResultExportController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

    private final ResultExport export;

    public ResultExportController(ResultExport export) {
        this.export = export;
    }

    @GetMapping("/preview")
    public ResponseEntity<ResultExport.Preview> preview(@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(export.preview(id));
    }

    @PostMapping
    public ResponseEntity<byte[]> download(@PathVariable long id, @RequestParam(defaultValue = "XLSX") String format,
            @RequestParam(defaultValue = "false") boolean contacts, @RequestParam(defaultValue = "false") boolean acknowledged,
            Principal principal) throws IOException {
        if (contacts && !acknowledged) {
            throw new ResponseStatusException(BAD_REQUEST, "RESULT_EXPORT_CONTACT_CONFIRMATION_REQUIRED");
        }
        var type = format(format);
        var file = export.download(id, type, contacts, principal.getName());
        boolean spreadsheet = type == ResultExportFormat.XLSX;
        var filename = "1padel-results-" + id + "-" + (file.preliminary() ? "provisional" : "final")
                + (contacts ? "-contacts" : "") + (spreadsheet ? ".xlsx" : ".zip");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(spreadsheet ? XLSX : ZIP)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Results-State", file.preliminary() ? "PROVISIONAL" : "FINAL")
                .body(file.body());
    }

    @ExceptionHandler(ResultExport.NotFound.class)
    public ResponseEntity<Void> tournamentNotFound() {
        return ResponseEntity.notFound().build();
    }

    private ResultExportFormat format(String value) {
        try {
            return ResultExportFormat.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "RESULT_EXPORT_INVALID_FORMAT");
        }
    }
}
