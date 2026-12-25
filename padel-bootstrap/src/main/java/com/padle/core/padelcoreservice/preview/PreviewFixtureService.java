package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PreviewFixtureOperations;
import com.padle.core.application.preview.PreviewFixtureState;
import com.padle.core.application.preview.PreviewFixtureStorage;
import com.padle.core.padelcoreservice.service.TournamentService;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static com.padle.core.application.registration.RegistrationStatus.CONFIRMED;
import static com.padle.core.application.registration.RegistrationStatus.SOLO_SEARCH;
import static com.padle.core.application.registration.RegistrationStatus.WAITLIST;

@Service
@Profile("preview")
@Transactional(readOnly = true)
public class PreviewFixtureService extends PreviewFixtureOperations {
    public PreviewFixtureService(PreviewFixtureState state, PreviewFixtureStorage storage, PreviewProperties properties,
            PasswordEncoder passwords, ObjectMapper json, TournamentService tournaments) {
        super(state, storage, properties.instanceId(), () -> passwords.encode(properties.fixturePassword()),
                new PreviewFixtureJson<>(json, Fixtures.class), new Tournaments() {
                    public void cancelRegistration(long event, long player, String reason) {
                        tournaments.cancelRegistration(event, player, reason);
                    }
                    public void remove(long event) {
                        tournaments.deactivateTournament(event);
                        tournaments.deleteTournament(event);
                    }
                });
    }
}
