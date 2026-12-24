package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.PreviewEloCalculation;
import com.padle.core.application.elo.PreviewEloCorrections;
import com.padle.core.application.elo.PreviewEloReplay;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("preview")
@ConditionalOnProperty("app.preview.elo-history")
public class PreviewEloHistory extends PreviewEloCalculation {
    public PreviewEloHistory(ObjectMapper mapper, @Value("${app.preview.elo-history}") Path path, PreviewEloCorrections storage,
                             PreviewEloLiveEvents liveEvents, PreviewConfiguration.DatabaseIdentity identity,
                             @Value("${app.preview.elo-start-step:0}") int startStep,
                             @Value("${app.preview.elo-include-test-results:true}") boolean includeTestResults)
            throws IOException {
        super(load(mapper, path), storage, liveEvents.results(), startStep, includeTestResults);
    }

    private static PreviewEloReplay.History load(ObjectMapper mapper, Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            return mapper.readValue(input, PreviewEloReplay.History.class);
        }
    }
}
