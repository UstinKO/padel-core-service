package com.padle.core.application.results;

import com.padle.core.application.results.ResultExport;
import com.padle.core.application.results.ResultExportAudit;
import com.padle.core.application.results.ResultExportFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
@RequiredArgsConstructor
public class ResultExportService implements ResultExport {
    private final ResultReport.Reader snapshots;
    private final ResultReport.Writer files;
    private final ResultExportAudit audit;

    @Override
    public Preview preview(long tournamentId) {
        var report = snapshots.read(tournamentId, false);
        return new Preview(report.preliminary(), report.participants().size(), report.matches().size(), report.warnings());
    }

    @Override
    public Download download(long tournamentId, ResultExportFormat format, boolean contacts, String actor)
            throws IOException {
        var report = snapshots.read(tournamentId, contacts);
        var body = files.write(report, format);
        audit.record(new ResultExportAudit.Entry(actor, report.tournament().id(), format,
                report.contacts(), report.participants().size(), report.matches().size()));
        return new Download(report.preliminary(), body);
    }
}
