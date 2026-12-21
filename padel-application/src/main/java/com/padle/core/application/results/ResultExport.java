package com.padle.core.application.results;

import java.io.IOException;
import java.util.List;

public interface ResultExport {

    Preview preview(long tournamentId);

    Download download(long tournamentId, ResultExportFormat format, boolean contacts, String actor) throws IOException;

    record Preview(boolean preliminary, int participants, int matches, List<String> warnings) {}

    record Download(boolean preliminary, byte[] body) {}

    final class NotFound extends RuntimeException {
        public NotFound(Throwable cause) {
            super(cause);
        }
    }
}
