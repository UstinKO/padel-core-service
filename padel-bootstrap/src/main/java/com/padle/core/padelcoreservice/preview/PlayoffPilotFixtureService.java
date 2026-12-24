package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PlayoffFixtureOperations;
import com.padle.core.application.preview.PreviewFixtureState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("preview")
@Transactional(readOnly = true)
public class PlayoffPilotFixtureService extends PlayoffFixtureOperations {
    public PlayoffPilotFixtureService(PreviewFixtureState state, PreviewProperties properties, PreviewFixtureService preview,
            PlayoffPilotData data, ObjectMapper json) {
        super(state, properties.instanceId(), preview, data, new PreviewFixtureJson<>(json, Fixtures.class));
    }
}
