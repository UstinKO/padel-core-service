package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PreviewFixtureState;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

@Service
@Profile("preview")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayoffPilotFixtureService {
    private final PreviewFixtureState state;
    private final PreviewProperties properties;
    private final PreviewFixtureService preview;
    private final PlayoffPilotData data;
    private final ObjectMapper json;

    public enum Stage { ROSTER, QUALIFIED, FINISHED }
    public record Accounts(long managerId, long foreignManagerId, long clubId, long foreignClubId,
                           List<Long> playerIds) { }
    public record Scenario(String key, int teamCount, Stage stage, long tournamentId, List<Long> teamIds) { }
    public record Fixtures(Accounts accounts, List<Scenario> scenarios) { }

    public Optional<Fixtures> snapshot() {
        return state.readPlayoff(properties.instanceId())
                .map(value -> json.readValue(value, Fixtures.class));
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
        state.lockPlayoff(properties.instanceId());
    }

    private Fixtures save(Accounts accounts) {
        var fixtures = new Fixtures(accounts, data.scenarios(accounts));
        state.savePlayoff(properties.instanceId(), json.writeValueAsString(fixtures));
        return fixtures;
    }
}
