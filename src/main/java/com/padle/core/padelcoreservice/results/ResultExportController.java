package com.padle.core.padelcoreservice.results;

import com.padle.core.application.results.ResultExportAudit;
import com.padle.core.application.results.ResultExportFormat;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.Principal;
import java.util.Locale;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/admin/tournaments/{id}/results-export")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class ResultExportController {
    private final ResultSnapshot snapshots;
    private final ResultFiles files;
    private final ResultExportAudit audit;

    @GetMapping("/preview")
    public ResponseEntity<ResultReport.Preview> preview(@PathVariable long id) {
        var report=snapshots.read(id,false);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ResultReport.Preview(
                report.preliminary(),report.participants().size(),report.matches().size(),report.warnings()));
    }

    @PostMapping
    public ResponseEntity<byte[]> download(@PathVariable long id,@RequestParam(defaultValue="XLSX") String format,
            @RequestParam(defaultValue="false") boolean contacts,@RequestParam(defaultValue="false") boolean acknowledged,Principal principal) throws IOException {
        if(contacts&&!acknowledged) throw new ResponseStatusException(BAD_REQUEST,"RESULT_EXPORT_CONTACT_CONFIRMATION_REQUIRED");
        var type=format(format);
        var report=snapshots.read(id,contacts);
        var body=files.write(report,type);
        audit.record(new ResultExportAudit.Entry(principal.getName(), report.tournament().id(), type,
                report.contacts(), report.participants().size(), report.matches().size()));
        var extension=type==ResultExportFormat.XLSX?"xlsx":"zip";
        var filename="1padel-results-"+id+"-"+(report.preliminary()?"provisional":"final")+(contacts?"-contacts":"")+"."+extension;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(type==ResultExportFormat.XLSX?
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":"application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options","nosniff").header("X-Results-State",report.preliminary()?"PROVISIONAL":"FINAL")
                .body(body);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Void> tournamentNotFound() {
        return ResponseEntity.notFound().build();
    }

    private ResultExportFormat format(String value) {
        try {return ResultExportFormat.valueOf(value.toUpperCase(Locale.ROOT));}
        catch(IllegalArgumentException invalid) {throw new ResponseStatusException(BAD_REQUEST,"RESULT_EXPORT_INVALID_FORMAT");}
    }
}
