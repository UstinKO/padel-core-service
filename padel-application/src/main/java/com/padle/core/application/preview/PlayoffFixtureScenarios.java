package com.padle.core.application.preview;

import com.padle.core.application.preview.PlayoffPilotFixtures.Accounts;
import com.padle.core.application.preview.PlayoffPilotFixtures.Scenario;
import com.padle.core.application.preview.PlayoffPilotFixtures.Stage;
import com.padle.core.application.preview.PreviewFixtureStorage.Player;
import com.padle.core.application.tournament.TournamentStatus;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class PlayoffFixtureScenarios {
    private final PreviewFixtureStorage storage;
    private final java.util.function.Supplier<String> passwordHash;
    public interface Playoff {
        long addTeam(long event, long firstPlayer, long secondPlayer);
        void initQualification(long event, int courts);
        long createQualificationMatch(long event, long first, long second, int court);
        void submitQualResult(long match, int first, int second);
        void initPlayoff(long event);
        void submitPlayoffResult(long match, int first, int second);
    }
    private final Playoff playoff;
    private final PlayoffPilotResults results;

    public Accounts accounts() {
        String hash = passwordHash.get();
        long club = storage.createPilotClub("Playoff pilot");
        long foreignClub = storage.createPilotClub("Playoff pilot other club");
        long manager = storage.createPilotManager("pilot-manager@example.test", club, hash);
        long foreignManager = storage.createPilotManager("pilot-foreign@example.test", foreignClub, hash);
        var players = IntStream.range(0, 32).mapToObj(index -> player(index, hash)).toList();
        return new Accounts(manager, foreignManager, club, foreignClub, players);
    }

    public List<Scenario> scenarios(Accounts accounts) {
        return List.of(scenario(accounts, 8, Stage.ROSTER), scenario(accounts, 8, Stage.QUALIFIED),
                scenario(accounts, 9, Stage.QUALIFIED), scenario(accounts, 16, Stage.QUALIFIED),
                scenario(accounts, 8, Stage.FINISHED));
    }

    private Scenario scenario(Accounts accounts, int count, Stage stage) {
        String key = stage.name().toLowerCase(Locale.ROOT) + "-" + count;
        long event = storage.createPilotEvent(accounts.clubId(), accounts.managerId(), "Playoff pilot " + key, count);
        var teams = IntStream.range(0, count).mapToObj(index -> team(event, accounts.playerIds(), index)).toList();
        if (stage != Stage.ROSTER) {
            qualify(event, teams);
        }
        if (stage == Stage.FINISHED) {
            finish(event);
        }
        return new Scenario(key, count, stage, event, teams);
    }

    private long player(int index, String hash) {
        String email = "pilot-player-" + index + "@example.test";
        String phone = "+549110009" + "%04d".formatted(index);
        return storage.createPlayer(new Player("Pilot", "Player " + index, email, hash, phone));
    }

    private long team(long event, List<Long> players, int index) {
        return playoff.addTeam(event, players.get(index * 2), players.get(index * 2 + 1));
    }

    private void qualify(long event, List<Long> teams) {
        playoff.initQualification(event, 8);
        int score = 0;
        for (int index = 0; index + 1 < teams.size(); index += 2) {
            playQualification(event, teams.get(index), teams.get(index + 1), score++);
        }
        if (teams.size() == 9) {
            playQualification(event, teams.get(1), teams.get(8), score++);
        }
        for (int index = 0; index + 2 < teams.size(); index += 4) {
            playQualification(event, teams.get(index), teams.get(index + 2), score++);
        }
        int firstLoser = teams.size() == 9 ? 3 : 1;
        for (int index = firstLoser; index + 2 < teams.size(); index += 4) {
            playQualification(event, teams.get(index), teams.get(index + 2), score++);
        }
        if (teams.size() == 9) {
            playQualification(event, teams.get(7), teams.get(8), score);
        }
        if (!qualified(event, teams)) {
            throw new IllegalStateException("Квалификация пилота не завершена");
        }
    }

    private void playQualification(long event, long first, long second, int index) {
        long match = playoff.createQualificationMatch(event, first, second, 1);
        playoff.submitQualResult(match, 6, index % 6);
    }

    private boolean qualified(long event, List<Long> teams) {
        var appearances = results.completedQualificationTeamIds(event);
        return teams.stream().allMatch(team -> appearances.stream().filter(team::equals).count() == 2);
    }

    private void finish(long event) {
        playoff.initPlayoff(event);
        for (int stage = 0; stage < 8; stage++) {
            var current = results.activePlayoffMatchIds(event);
            if (current.isEmpty()) {
                break;
            }
            current.forEach(match -> playoff.submitPlayoffResult(match, 6, 3));
        }
        if (results.tournamentStatus(event) != TournamentStatus.FINALIZADO) {
            throw new IllegalStateException("Финал пилота не завершён");
        }
    }
}
