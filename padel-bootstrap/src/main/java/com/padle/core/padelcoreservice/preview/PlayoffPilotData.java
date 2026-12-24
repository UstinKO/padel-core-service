package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PlayoffFixtureScenarios;
import com.padle.core.application.preview.PlayoffPilotResults;
import com.padle.core.application.preview.PreviewFixtureStorage;
import com.padle.core.padelcoreservice.service.americano.PlayoffFixtureActions;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile("preview")
class PlayoffPilotData extends PlayoffFixtureScenarios {
    PlayoffPilotData(PreviewFixtureStorage storage, PreviewProperties properties, PasswordEncoder passwords,
            PlayoffFixtureActions playoff, PlayoffPilotResults results) {
        super(storage, () -> passwords.encode(properties.fixturePassword()), playoff, results);
    }
}
