package com.padle.core.application.preview;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayoffFixtureOperations implements PlayoffPilotFixtures {
    private final PreviewFixtureState state;
    private final java.util.UUID instanceId;
    private final PreviewFixtureOperations preview;
    private final PlayoffFixtureScenarios data;
    private final FixtureCodec<Fixtures> json;

    public Optional<Fixtures> snapshot() {
        return state.readPlayoff(instanceId)
                .map(json::read);
    }

    @Transactional
    public Fixtures seed() {
        lock();
        return snapshot().orElseGet(() -> save(data.accounts()));
    }

    @Transactional
    public Fixtures reset() {
        lock();
        return snapshot().map(previous -> {
            previous.scenarios().forEach(scenario -> preview.removeEvent(scenario.tournamentId()));
            return save(previous.accounts());
        }).orElseGet(() -> save(data.accounts()));
    }

    private void lock() {
        // Действующая проверка имени БД и UUID выполняется до любой записи пилота.
        preview.seed();
        state.lockPlayoff(instanceId);
    }

    private Fixtures save(Accounts accounts) {
        var fixtures = new Fixtures(accounts, data.scenarios(accounts));
        state.savePlayoff(instanceId, json.write(fixtures));
        return fixtures;
    }
}
