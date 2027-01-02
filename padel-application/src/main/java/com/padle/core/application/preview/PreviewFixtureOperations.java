package com.padle.core.application.preview;

import com.padle.core.application.preview.PreviewFixtureStorage.Player;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;
import java.util.List;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import static com.padle.core.application.registration.RegistrationStatus.CONFIRMED;
import static com.padle.core.application.registration.RegistrationStatus.SOLO_SEARCH;
import static com.padle.core.application.registration.RegistrationStatus.WAITLIST;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PreviewFixtureOperations implements PreviewFixtures {
    private final PreviewFixtureState state;
    private final PreviewFixtureStorage storage;
    private final java.util.UUID instanceId;
    private final java.util.function.Supplier<String> passwordHash;
    private final FixtureCodec<Fixtures> json;
    public interface Tournaments {
        void cancelRegistration(long event, long player, String reason);
        void remove(long event);
    }
    private final Tournaments tournaments;

    public Fixtures snapshot() {
        String saved = state.read(instanceId)
                .orElseThrow(() -> new IllegalStateException("Preview ещё не подготовлен"));
        return json.read(saved);
    }

    @Transactional
    public Fixtures seed() {
        String saved = state.lock(instanceId);
        return saved.isEmpty() ? createFixtures() : json.read(saved);
    }

    @Transactional
    public Fixtures reset() {
        String saved = state.lock(instanceId);
        return saved.isEmpty() ? createFixtures() : recreateEvents(json.read(saved));
    }

    private Fixtures createFixtures() {
        String hash = passwordHash.get();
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
    public void removeEvent(long id) {
        storage.deleteEventPaymentAndMarketingData(id);
        tournaments.remove(id);
    }

    private Fixtures save(Fixtures fixtures) {
        state.save(instanceId, json.write(fixtures));
        return fixtures;
    }
}
