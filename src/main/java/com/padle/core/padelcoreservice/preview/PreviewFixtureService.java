package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PreviewFixtureState;
import com.padle.core.application.preview.PreviewFixtureStorage;
import com.padle.core.application.preview.PreviewFixtureStorage.Player;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.service.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.stream.IntStream;

import static com.padle.core.application.registration.RegistrationStatus.CONFIRMED;
import static com.padle.core.application.registration.RegistrationStatus.SOLO_SEARCH;
import static com.padle.core.application.registration.RegistrationStatus.WAITLIST;

@Service
@Profile("preview")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PreviewFixtureService {
    private final PreviewFixtureState state;
    private final PreviewFixtureStorage storage;
    private final PreviewProperties properties;
    private final PasswordEncoder passwords;
    private final ObjectMapper json;
    private final TournamentService tournaments;

    public record Fixtures(long ownerId, long clubId, List<Long> playerIds, List<Long> tournamentIds) { }

    public Fixtures snapshot() {
        String saved = state.read(properties.instanceId())
                .orElseThrow(() -> new IllegalStateException("Preview ещё не подготовлен"));
        return json.readValue(saved, Fixtures.class);
    }

    @Transactional
    public Fixtures seed() {
        String saved = state.lock(properties.instanceId());
        return saved.isEmpty() ? createFixtures() : json.readValue(saved, Fixtures.class);
    }

    @Transactional
    public Fixtures reset() {
        String saved = state.lock(properties.instanceId());
        return saved.isEmpty() ? createFixtures() : recreateEvents(json.readValue(saved, Fixtures.class));
    }

    private Fixtures createFixtures() {
        String hash = passwords.encode(properties.fixturePassword());
        long owner = storage.createPreviewOwner(hash);
        long club = storage.createPreviewClub(owner);
        var players = IntStream.range(0, 8).mapToObj(index -> player(index, hash)).toList();
        return save(new Fixtures(owner, club, players, events(club, owner, players)));
    }

    private Fixtures recreateEvents(Fixtures fixtures) {
        fixtures.tournamentIds().forEach(this::removeEvent);
        return save(new Fixtures(fixtures.ownerId(), fixtures.clubId(), fixtures.playerIds(),
                events(fixtures.clubId(), fixtures.ownerId(), fixtures.playerIds())));
    }

    private long player(int index, String hash) {
        String email = index == 7 ? "preview-guest@1padel.guest" : "preview-player-" + index + "@example.test";
        return storage.createPlayer(new Player("Preview", "Player " + index, email, hash, "+549110000120" + index));
    }

    private List<Long> events(long club, long owner, List<Long> players) {
        var events = IntStream.range(0, 6).mapToObj(index -> event(index, club, owner)).toList();
        storage.createRegistration(events.get(0), players.get(0), CONFIRMED, false);
        storage.createRegistration(events.get(1), players.get(0), CONFIRMED, false);
        pair(events.get(2), players.get(0), players.get(1), CONFIRMED);
        pair(events.get(2), players.get(2), players.get(3), WAITLIST);
        storage.createRegistration(events.get(3), players.get(0), SOLO_SEARCH, true);
        pair(events.get(4), players.get(0), players.get(7), CONFIRMED);
        storage.createRegistration(events.get(5), players.get(0), CONFIRMED, false);
        tournaments.cancelRegistration(events.get(5), players.get(0), "Preview");
        return events;
    }

    private long event(int index, long club, long owner) {
        TournamentType type = switch (index) {
            case 0 -> TournamentType.KING_OF_COURT;
            case 2, 3, 4 -> TournamentType.AMERICANO_TEAMS;
            default -> TournamentType.AMERICANO;
        };
        Modalidad mode = type == TournamentType.AMERICANO_TEAMS ? Modalidad.DOBLES : Modalidad.INDIVIDUAL;
        return storage.createPreviewEvent(club, owner, "Preview " + index, type, mode);
    }

    private void pair(long event, long first, long second, RegistrationStatus status) {
        long firstRegistration = storage.createRegistration(event, first, status, true);
        long secondRegistration = storage.createRegistration(event, second, status, true);
        storage.linkPair(firstRegistration, secondRegistration, first, second);
    }

    @Transactional
    void removeEvent(long id) {
        storage.deleteEventPaymentAndMarketingData(id);
        tournaments.deactivateTournament(id);
        tournaments.deleteTournament(id);
    }

    private Fixtures save(Fixtures fixtures) {
        state.save(properties.instanceId(), json.writeValueAsString(fixtures));
        return fixtures;
    }
}
