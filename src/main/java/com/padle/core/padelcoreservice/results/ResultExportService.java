package com.padle.core.padelcoreservice.results;

import com.padle.core.application.results.ResultExport;
import com.padle.core.application.results.ResultExportAudit;
import com.padle.core.application.results.ResultExportFormat;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
@RequiredArgsConstructor
public class ResultExportService implements ResultExport {
    private final ResultSnapshot snapshots;
    private final ResultFiles files;
    private final ResultExportAudit audit;

    @Override
    public Preview preview(long tournamentId) {
        var report = read(tournamentId, false);
        return new Preview(report.preliminary(), report.participants().size(), report.matches().size(), report.warnings());
    }

    @Override
    public Download download(long tournamentId, ResultExportFormat format, boolean contacts, String actor)
            throws IOException {
        var report = read(tournamentId, contacts);
        var body = files.write(report, format);
        audit.record(new ResultExportAudit.Entry(actor, report.tournament().id(), format,
                report.contacts(), report.participants().size(), report.matches().size()));
        return new Download(report.preliminary(), body);
    }

    private ResultReport read(long tournamentId, boolean contacts) {
        try {
            return snapshots.read(tournamentId, contacts);
        } catch (ResourceNotFoundException missing) {
            throw new NotFound(missing);
        }
    }
}
