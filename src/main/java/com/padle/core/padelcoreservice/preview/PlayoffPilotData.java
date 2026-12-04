package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.PlayoffPilotResults;
import com.padle.core.application.preview.PreviewFixtureStorage;
import com.padle.core.application.preview.PreviewFixtureStorage.Player;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.preview.PlayoffPilotFixtureService.Accounts;
import com.padle.core.padelcoreservice.preview.PlayoffPilotFixtureService.Scenario;
import com.padle.core.padelcoreservice.preview.PlayoffPilotFixtureService.Stage;
import com.padle.core.padelcoreservice.service.americano.PlayoffFixtureActions;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

@Component
@Profile("preview")
@RequiredArgsConstructor
class PlayoffPilotData {
    private final PreviewFixtureStorage storage;
    private final PreviewProperties properties;
    private final PasswordEncoder passwords;
    private final PlayoffFixtureActions playoff;
    private final PlayoffPilotResults results;

    Accounts accounts() {
        String hash = passwords.encode(properties.fixturePassword());
        long club = storage.createPilotClub("Playoff pilot");
        long foreignClub = storage.createPilotClub("Playoff pilot other club");
        long manager = storage.createPilotManager("pilot-manager@example.test", club, hash);
        long foreignManager = storage.createPilotManager("pilot-foreign@example.test", foreignClub, hash);
        var players = IntStream.range(0, 32).mapToObj(index -> player(index, hash)).toList();
        return new Accounts(manager, foreignManager, club, foreignClub, players);
    }

    List<Scenario> scenarios(Accounts accounts) {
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
        var request = new TeamPlayoffAddTeamRequest();
        request.setPlayer1Id(players.get(index * 2));
        request.setPlayer2Id(players.get(index * 2 + 1));
        request.setRegistrationSource("ADMIN_MANUAL");
        request.setHasPaid(true);
        request.setAttended(true);
        return playoff.addTeam(event, request);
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
