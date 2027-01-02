package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.engines.playoff.PlayoffFormat;
import com.padle.core.application.conduct.playoff.PlayoffCourtCommands;
import com.padle.core.application.conduct.playoff.PlayoffPairs;
import com.padle.core.application.conduct.playoff.PlayoffConduct;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import com.padle.core.application.conduct.history.ConductAction;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchSuggestionDto;
import com.padle.core.web.live.PublicLiveDtos;
import com.padle.core.padelcoreservice.service.PublicLiveService;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Сквозные regression-тесты полного цикла Team Playoff (квалификация → плей-офф → финал)
 * для каждого N от 8 до 16 — весь поддерживаемый диапазон.
 * <p>
 * Гоняет турнир через реальный {@link TeamPlayoffService} (не HTTP) с реальной БД —
 * {@code @Transactional} на тесте откатывает все изменения после каждого прогона,
 * поэтому общие dev-данные (турнир из ручной проверки и т.п.) не затрагиваются.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
@Transactional
class TeamPlayoffEndToEndTest {

    @Autowired
    private TeamPlayoffService playoffService;
    @Autowired
    private TournamentRepository tournamentRepository;
    @Autowired
    private ClubRepository clubRepository;
    @Autowired
    private PlayerRepository playerRepository;
    @Autowired
    private AmericanoTeamRepository teamRepository;
    @Autowired
    private AmericanoMatchRepository matchRepository;

    @Autowired
    private TournamentConductHistory history;
    @Autowired
    private TeamPlayoffCourts courts;
    @Autowired
    private com.padle.core.padelcoreservice.service.PaymentService paymentService;
    @Autowired
    private com.padle.core.padelcoreservice.service.PaymentAttendanceWorkflow paymentAttendance;
    @Autowired
    private com.padle.core.persistence.tournament.TournamentRegistrationRepository registrationRepository;
    @Autowired
    private PlayoffPairExchange exchange;
    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;
    @Autowired
    private PublicLiveService publicLive;
    @Autowired
    private TeamPlayoffOpponentSources opponentSources;

    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void attachLogCapture() {
        logAppender = new ListAppender<>();
        logAppender.start();
        ((Logger) LoggerFactory.getLogger(TeamPlayoffService.class)).addAppender(logAppender);
    }

    @AfterEach
    void detachLogCapture() {
        ((Logger) LoggerFactory.getLogger(TeamPlayoffService.class)).detachAppender(logAppender);
    }

    @ParameterizedTest
    @CsvSource({"8,4", "8,5", "9,4", "9,5", "10,4", "10,5", "11,4", "11,5", "12,4", "12,5",
            "13,4", "13,5", "14,4", "14,5", "15,4", "15,5", "16,4", "16,5"})
    void asynchronousFullTournamentUsesAllCourtsAndRechecksEveryAssignment(int count, int courts) {
        long tournament = createTournament(count);
        var teams = createTeams(tournament, count);
        playoffService.initQualification(tournament, courts);
        var running = new HashMap<Long, Integer>();
        for (int tick = 0; tick < 300; tick++) {
            final int now = tick;
            var completed = running.entrySet().stream().filter(e -> e.getValue() <= now).map(Map.Entry::getKey).toList();
            for (long id : completed) {
                playoffService.submitQualResult(id, id % 2 == 0 ? 6 : 3, id % 2 == 0 ? 3 : 6);
                running.remove(id);
            }
            var occupied = playoffService.getActiveMatches(tournament).stream()
                    .map(Match::getCourtNumber).collect(Collectors.toSet());
            var suggestions = playoffService.suggestSecondRoundPairings(tournament).iterator();
            for (int court = 1; court <= courts && suggestions.hasNext(); court++) {
                if (occupied.contains(court)) continue;
                var pair = suggestions.next();
                var match = playoffService.createQualificationMatch(tournament, pair.getTeam1().getId(), pair.getTeam2().getId(), court);
                running.put(match.getId(), tick + 5 + (int) (match.getId() % 17));
            }
            if (playoffService.isQualificationDone(tournament)) break;
        }
        assertThat(playoffService.isQualificationDone(tournament)).isTrue();
        assertEachTeamPlayedExactlyTwoQualMatches(tournament, teams);
        assertNoRematchesWithinQualification(tournament);
        playoffService.initPlayoff(tournament);
        var active = playoffService.getActiveMatches(tournament);
        assertThat(active).hasSizeLessThanOrEqualTo(courts);
        assertThat(active).allMatch(m -> m.getCourtNumber() != null && m.getCourtNumber() >= 1 && m.getCourtNumber() <= courts);
        assertThat(active.stream().map(Match::getCourtNumber).distinct().count()).isEqualTo(active.size());
        assertQuarterFinalSeedingMatchesSpecTable(tournament, count);
        playThroughPlayoff(tournament);
        assertChampionAndRunnerUpDetermined(tournament);
        assertNoUnexplainedRematchesInPlayoff(tournament);
        assertPublicSnapshotMatchesBracket(tournament);
        assertThat(publicLive.snapshot(tournament).metadata().phase().name()).isEqualTo("FINISHED");
        assertThat(playoffService.getActiveMatches(tournament)).isEmpty();
        assertThat(playoffService.getQueue(tournament)).isEmpty();
        assertThat(playoffService.qualificationSchedulingState(tournament).teams())
                .allSatisfy(team -> {
                    assertThat(team.state()).isEqualTo("finished");
                    assertThat(team.currentSeconds()).isNull();
                    assertThat(team.intervals()).noneMatch(PlayoffConduct.TeamPause::current);
                });
        assertThat(matchRepository.findByTournamentIdAndPhase(tournament, TournamentPhase.PLAYOFF))
                .allSatisfy(match -> {
                    assertThat(match.isCompleted()).isTrue();
                    assertThat(match.getRound().isCompleted()).isTrue();
                });
    }

    @Test
    void recommendsFirstGamesButAllowsASafeManualSecondGame() {
        long tournament = createTournament(14);
        var teams = createTeams(tournament, 14);
        playoffService.initQualification(tournament, 4);
        for (int index = 0; index < 12; index += 2) {
            var match = playoffService.createQualificationMatch(tournament, teams.get(index).getId(),
                    teams.get(index + 1).getId(), 1);
            playoffService.submitQualResult(match.getId(), 6, 2);
        }
        var recommended = playoffService.suggestSecondRoundPairings(tournament).get(0);
        assertThat(recommended.isFirstMatch()).isTrue();
        assertThat(List.of(recommended.getTeam1().getId(), recommended.getTeam2().getId()))
                .containsExactlyInAnyOrder(teams.get(12).getId(), teams.get(13).getId());
        var manual = playoffService.createQualificationMatch(tournament, teams.get(0).getId(),
                teams.get(2).getId(), 1);
        assertThat(manual.getCourtNumber()).isEqualTo(1);
        assertThat(manual.isInProgress()).isTrue();
        assertThat(playoffService.suggestSecondRoundPairings(tournament).get(0).isFirstMatch()).isTrue();
    }

    @Test
    void noShowDoesNotRemainInTheQuarterfinalWinnerSources() {
        long tournament = createTournament(11);
        var teams = createTeams(tournament, 11);
        playoffService.markNoShow(teams.get(10).getId());
        runQualification(tournament, teams.subList(0, 10));
        playoffService.initPlayoff(tournament);
        playThroughPlayoff(tournament);
        assertThat(playoffService.getPlayoffMatches(tournament)).allMatch(m ->
                !teams.get(10).getId().equals(m.getTeam1Id()) && !teams.get(10).getId().equals(m.getTeam2Id()));
        assertThat(tournamentRepository.findById(tournament).orElseThrow().getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
    }

    @Test
    void positiveTwelveAndFirstSavedResultTimeSurviveCorrectionAndQueue() {
        long tournament = createTournament(12);
        var teams = createTeams(tournament, 12);
        playoffService.initQualification(tournament, 5);
        MatchState first = null;
        for (int team = 0; team < 12; team += 2) {
            var match = playoffService.createQualificationMatch(tournament, teams.get(team).getId(), teams.get(team + 1).getId(), 1);
            playoffService.submitQualResult(match.getId(), 6, 2);
            if (first == null) first = match;
        }
        var completed = first.getCompletedAt();
        assertThat(completed).isNotNull();
        playoffService.submitQualResult(first.getId(), 6, 4);
        playoffService.submitQualResult(first.getId(), 6, 4);
        assertThat(first.getCompletedAt()).isEqualTo(completed);
        matchRepository.flush();
        var stored = jdbc.sql("SELECT completed_at FROM americano_matches_db WHERE id = :id")
                .param("id", first.getId()).query(java.time.LocalDateTime.class).single();
        var legacySnapshot = jdbc.sql("SELECT CAST(to_jsonb(m) - 'pairing_confirmed' - 'pairing_override_reason' - 'completed_at' AS text) FROM americano_matches_db m WHERE id = :id")
                .param("id", first.getId()).query(String.class).single();
        jdbc.sql("DELETE FROM americano_matches_db WHERE id = :id").param("id", first.getId()).update();
        jdbc.sql("INSERT INTO americano_matches_db SELECT * FROM jsonb_populate_record(NULL::americano_matches_db, CAST(:row AS jsonb))")
                .param("row", legacySnapshot).update();
        assertThat(jdbc.sql("SELECT completed_at FROM americano_matches_db WHERE id = :id")
                .param("id", first.getId()).query(java.time.LocalDateTime.class).single()).isEqualTo(stored);
        assertThat(jdbc.sql("SELECT pairing_confirmed FROM americano_matches_db WHERE id = :id")
                .param("id", first.getId()).query(Boolean.class).single()).isTrue();
        for (var pair : List.of(new int[]{2,4}, new int[]{6,8}, new int[]{1,3}, new int[]{5,7}, new int[]{9,11}, new int[]{10,12})) {
            var match = playoffService.queueQualificationMatch(tournament, teams.get(pair[0]-1).getId(), teams.get(pair[1]-1).getId());
            assertThat(playoffService.getQueue(tournament)).anySatisfy(queued -> {
                assertThat(queued.getId()).isEqualTo(match.getId());
                assertThat(queued.getTeam1WaitingSeconds()).isNotNull();
                assertThat(queued.getTeam2WaitingSeconds()).isNotNull();
            });
            playoffService.assignCourtToQueuedMatch(match.getId(), 1);
            playoffService.submitQualResult(match.getId(), 6, 2);
        }
        assertNoRematchesWithinQualification(tournament);
        assertEachTeamPlayedExactlyTwoQualMatches(tournament, teams);
    }

    @ParameterizedTest(name = "{0} equipos")
    @ValueSource(ints = {8, 9, 10, 11, 12, 13, 14, 15, 16})
    void fullTournament_satisfiesAllInvariants(int teamCount) {
        Long tournamentId = createTournament(teamCount);
        List<TeamState> teams = createTeams(tournamentId, teamCount);

        runQualification(tournamentId, teams);
        assertEachTeamPlayedExactlyTwoQualMatches(tournamentId, teams);
        assertNoRematchesWithinQualification(tournamentId);

        playoffService.initPlayoff(tournamentId);
        assertQuarterFinalSeedingMatchesSpecTable(tournamentId, teamCount);
        assertPublicSnapshotMatchesBracket(tournamentId);

        playThroughPlayoff(tournamentId);
        assertNoUnexplainedRematchesInPlayoff(tournamentId);
        assertChampionAndRunnerUpDetermined(tournamentId);
        assertPublicSnapshotMatchesBracket(tournamentId);
        assertThat(publicLive.snapshot(tournamentId).metadata().phase().name()).isEqualTo("FINISHED");
        assertEliminatedTeamsExposeCorrectStage(tournamentId, teams);
    }

    /**
     * Из 8 зарегистрированных команд 1 отмечается «не пришла» до начала игр —
     * квалификация проходит только между оставшимися 7, и {@code canInitPlayoff}/{@code initPlayoff}
     * считают 7 команд: команда NO_SHOW не попадает в посев плей-офф, хотя при 8 командах
     * (степень двойки) попала бы.
     */
    @Test
    void noShowTeam_excludedFromQualificationCountAndPlayoffSeeding() {
        Long tournamentId = createTournament(8);
        List<TeamState> teams = createTeams(tournamentId, 8);

        TeamState noShowTeam = teams.get(7);
        playoffService.markNoShow(noShowTeam.getId());

        List<TeamState> activeTeams = teams.subList(0, 7);
        runQualification(tournamentId, activeTeams);
        assertEachTeamPlayedExactlyTwoQualMatches(tournamentId, activeTeams);

        assertThat(playoffService.canInitPlayoff(tournamentId)).isTrue();

        playoffService.initPlayoff(tournamentId);

        List<AmericanoMatch> playoffMatches = matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);
        assertThat(playoffMatches).isNotEmpty();
        boolean noShowTeamSeeded = playoffMatches.stream()
                .anyMatch(m -> noShowTeam.getId().equals(m.getTeam1Id()) || noShowTeam.getId().equals(m.getTeam2Id()));
        assertThat(noShowTeamSeeded)
                .as("команда NO_SHOW не должна попасть ни в один матч плей-офф")
                .isFalse();

        long seededTeams = playoffMatches.stream()
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id()))
                .filter(Objects::nonNull)
                .distinct()
                .count();
        assertThat(seededTeams).isEqualTo(7);
        assertThat(matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.QUARTER_FINAL)).hasSize(3);
        playThroughPlayoff(tournamentId);
        assertChampionAndRunnerUpDetermined(tournamentId);
    }

    @Test
    void sevenTeamsKeepQualificationAndDirectSemifinalThroughFinal() {
        long tournament = createTournament(7);
        var participants = createTeams(tournament, 7);
        runQualification(tournament, participants);
        assertEachTeamPlayedExactlyTwoQualMatches(tournament, participants);
        var qualification = matchRepository.findByTournamentIdAndPhase(tournament, TournamentPhase.QUALIFICATION)
                .stream().map(match -> List.of(match.getId(), match.getTeam1Games(), match.getTeam2Games())).toList();
        long first = teamRepository.findPlayoffRankingByTournamentId(tournament).get(0).getId();
        playoffService.initPlayoff(tournament);
        assertThat(playoffService.getPlayoffMatches(tournament)).hasSize(6);
        assertThat(opponentSources.read(tournament).direct()).singleElement()
                .satisfies(direct -> assertThat(direct.team().id()).isEqualTo(first));
        assertThat(playoffService.getQualRanking(tournament).getRanking()).filteredOn(team -> team.getId().equals(first))
                .singleElement().satisfies(team -> assertThat(team.getTournamentStatus()).isEqualTo("ADVANCED"));
        assertThatThrownBy(() -> playoffService.regeneratePlayoff(tournament))
                .isInstanceOf(InvalidStateException.class).hasMessage("admin.playoff.swap.regen_blocked");
        assertThat(playoffService.getPlayoffMatches(tournament)).hasSize(6);
        assertThat(opponentSources.read(tournament).direct()).singleElement()
                .satisfies(direct -> assertThat(direct.team().id()).isEqualTo(first));
        playThroughPlayoff(tournament);
        assertChampionAndRunnerUpDetermined(tournament);
        assertPublicSnapshotMatchesBracket(tournament);
        assertThat(publicLive.snapshot(tournament).metadata().phase().name()).isEqualTo("FINISHED");
        assertThat(matchRepository.findByTournamentIdAndPhase(tournament, TournamentPhase.QUALIFICATION)
                .stream().map(match -> List.of(match.getId(), match.getTeam1Games(), match.getTeam2Games())).toList())
                .isEqualTo(qualification);
        assertThatThrownBy(() -> playoffService.regeneratePlayoff(tournament)).isInstanceOf(InvalidStateException.class);
    }

    /**
     * Команды приходят не одновременно — квалификация стартует всего от 2 команд,
     * не дожидаясь полного набора на четвертьфинал. Плей-офф здесь намеренно не проверяется —
     * он требует достаточного числа команд и стартует отдельной кнопкой позже.
     */
    @ParameterizedTest(name = "{0} equipos (solo calificación)")
    @ValueSource(ints = {2, 3})
    void qualificationStartsWithFewerThanFourTeams(int teamCount) {
        Long tournamentId = createTournament(teamCount);
        List<TeamState> teams = createTeams(tournamentId, teamCount);

        if (teamCount == 2) {
            for (int match = 0; match < 2; match++) {
                var fixture = playoffService.createQualificationMatch(tournamentId, teams.get(0).getId(), teams.get(1).getId(),
                        1, true, "В двухкомандной квалификации повтор неизбежен и подтверждён вручную");
                playoffService.submitQualResult(fixture.getId(), 6, 2);
            }
        } else runQualification(tournamentId, teams);
        assertEachTeamPlayedExactlyTwoQualMatches(tournamentId, teams);
    }

    @Test
    void restoresBracketWithItsOriginalMatchLinksAfterRegenerationAndResult() {
        long tournament = createTournament(10);
        runQualification(tournament, createTeams(tournament, 10));
        playoffService.initPlayoff(tournament);
        cancelUnplayedCourts(tournament);
        var original = playoffService.getPlayoffMatches(tournament).stream().map(BracketMatch::of).toList();
        playoffService.regeneratePlayoff(tournament);
        var playIn = playoffService.getPlayoffMatches(tournament).stream()
                .filter(match -> match.getPlayoffStage() == PlayoffStage.ROUND_OF_16).findFirst().orElseThrow();
        playoffService.submitPlayoffResult(playIn.getId(), 6, 3);

        Owner owner = Owner.builder().id(90001L).role(OwnerRole.SUPER_ADMIN).build();
        long beforeRegenerate = history.list(tournament, owner).stream()
                .filter(version -> version.action() == ConductAction.CHECKPOINT_REGENERATE_PLAYOFF)
                .findFirst().orElseThrow().id();
        history.restore(tournament, beforeRegenerate, history.revision(tournament), owner);

        assertThat(playoffService.getPlayoffMatches(tournament)).map(BracketMatch::of)
                .containsExactlyInAnyOrderElementsOf(original);
        assertThat(history.list(tournament, owner)).extracting(Version::action)
                .contains(ConductAction.REGENERATE_PLAYOFF, ConductAction.CHECKPOINT_RESTORE);
    }

    @Test
    void exchangeMovesPlayInLinkPreservesHistoryAndAdvancesWinners() {
        long tournament = createTournament(9);
        runQualification(tournament, createTeams(tournament, 9));
        playoffService.initPlayoff(tournament);
        var playIn = playoffService.getPlayoffMatches(tournament).stream()
                .filter(m -> m.getPlayoffStage() == PlayoffStage.ROUND_OF_16).findFirst().orElseThrow();
        playoffService.submitPlayoffResult(playIn.getId(), 6, 3);
        cancelUnplayedCourts(tournament);
        var routed = playoffService.getPlayoffMatches(tournament).stream()
                .filter(match -> match.getId().equals(playIn.getId())).findFirst().orElseThrow();
        Long sourceId = routed.getNextMatchId();
        int sourceSlot = routed.getNextMatchSlot();
        var source = matchRepository.findById(sourceId).orElseThrow();
        source.setPlayoffPlayStarted(null);
        var preview = exchange.options(sourceId, sourceSlot, false);
        var selected = preview.candidates().stream()
                .filter(option -> option.block() == null && !option.encounters().isEmpty())
                .findFirst().orElseThrow();
        assertThat(selected.confirmNotStarted()).isTrue();
        var command = new PlayoffPairs.Request(sourceSlot, selected.matchId(), selected.slot(), true, true, "Подтверждённое ручное исключение для проверки истории обмена");
        var oldQualification = matchRepository.findByTournamentIdAndPhase(tournament, TournamentPhase.QUALIFICATION)
                .stream().map(BracketMatch::of).toList();
        var saved = exchange.exchange(sourceId, command);
        assertThat(saved.rematchConfirmed()).isTrue();
        assertThat(saved.firstBefore()).isEqualTo(preview.current());
        assertThat(saved.firstAfter()).isEqualTo(selected.firstAfter());
        var moved = playoffService.getPlayoffMatches(tournament).stream()
                .filter(match -> match.getId().equals(playIn.getId())).findFirst().orElseThrow();
        assertThat(moved.getNextMatchId()).isEqualTo(selected.matchId());
        assertThat(moved.getNextMatchSlot()).isEqualTo(selected.slot());
        assertThat(moved.getTeam1Games()).isEqualTo(6);
        assertThat(moved.getTeam2Games()).isEqualTo(3);
        assertThat(matchRepository.findByTournamentIdAndPhase(tournament, TournamentPhase.QUALIFICATION))
                .map(BracketMatch::of).containsExactlyElementsOf(oldQualification);
        var owner = Owner.builder().id(90001L).role(OwnerRole.SUPER_ADMIN).build();
        var latest = history.list(tournament, owner).get(0);
        assertThat(latest.action()).isEqualTo(ConductAction.PLAYOFF_SWAP);
        assertThat(history.preview(tournament, latest.id(), owner).playoffSwap()).isEqualTo(saved);
        assertThat(history.list(tournament, owner)).extracting(Version::action)
                .contains(ConductAction.CHECKPOINT_PLAYOFF_SWAP);

        var qf = matchRepository.findByTournamentIdAndPlayoffStage(tournament, PlayoffStage.QUARTER_FINAL);
        for (var match : qf) {
            if (match.getCourtNumber() == null) {
                playoffService.confirmPlayoffPair(match.getId(), true, "Явное исключение сценария ручной перестановки");
                playoffService.assignCourtToQueuedMatch(match.getId(), 1);
            }
            playoffService.submitPlayoffResultForPair(match.getId(), 6, 4, match.getTeam1Id(), match.getTeam2Id());
        }
        assertThat(matchRepository.findByTournamentIdAndPlayoffStage(tournament, PlayoffStage.SEMI_FINAL))
                .flatExtracting(match -> List.of(match.getTeam1Id(), match.getTeam2Id()))
                .containsExactlyInAnyOrderElementsOf(qf.stream().map(AmericanoMatch::getTeam1Id).toList());
    }

    @Test
    void completedMatchCanOnlyBeCorrectedWithNewScoreAndOldScoreIsAudited() {
        long tournament = createTournament(8);
        runQualification(tournament, createTeams(tournament, 8));
        playoffService.initPlayoff(tournament);
        var quarterfinals = matchRepository.findByTournamentIdAndPlayoffStage(tournament, PlayoffStage.QUARTER_FINAL);
        var completed = quarterfinals.get(0);
        var started = quarterfinals.get(1);
        exchange.markStarted(started.getId());
        playoffService.submitPlayoffResult(completed.getId(), 5, 6);
        assertThat(exchange.options(completed.getId(), 1, false).block()).endsWith(".completed");
        assertThat(exchange.options(started.getId(), 1, false).block()).endsWith(".started");
        var selected = exchange.options(completed.getId(), 1, true).candidates().stream()
                .filter(option -> option.matchId().equals(started.getId()) && option.block() == null)
                .findFirst().orElseThrow();
        var command = new PlayoffPairs.Request(1, selected.matchId(), selected.slot(), true, true, "Подтверждённое ручное исключение для проверки истории обмена");
        assertThatThrownBy(() -> exchange.correct(completed.getId(),
                new PlayoffPairs.Correction(command, true, null, null)))
                .isInstanceOf(InvalidStateException.class).hasMessageEndingWith(".correct_score");
        var saved = exchange.correct(completed.getId(), new PlayoffPairs.Correction(command, true,
                new PlayoffPairs.Score(6, 2), new PlayoffPairs.Score(4, 6)));
        assertThat(saved.firstBefore().firstGames()).isEqualTo(5);
        assertThat(saved.firstBefore().secondGames()).isEqualTo(6);
        assertThat(saved.firstAfter().firstGames()).isEqualTo(6);
        assertThat(saved.firstAfter().secondGames()).isEqualTo(2);
        assertThat(started.isCompleted()).isTrue();
        var owner = Owner.builder().id(90001L).role(OwnerRole.SUPER_ADMIN).build();
        var latest = history.list(tournament, owner).get(0);
        assertThat(latest.action()).isEqualTo(ConductAction.PLAYOFF_PAIR_CORRECTED);
        assertThat(history.preview(tournament, latest.id(), owner).playoffSwap()).isEqualTo(saved);
        assertThatThrownBy(() -> playoffService.submitPlayoffResultForPair(completed.getId(), 3, 6,
                saved.firstBefore().first().id(), saved.firstBefore().second().id()))
                .isInstanceOf(InvalidStateException.class).hasMessage("conduct.history.stale");
    }

    private record BracketMatch(Long id, Long first, Long second, Long next, Integer slot) {
        static BracketMatch of(AmericanoMatch match) {
            return new BracketMatch(match.getId(), match.getTeam1Id(), match.getTeam2Id(),
                    match.getNextMatchId(), match.getNextMatchSlot());
        }

        static BracketMatch of(Match match) {
            return new BracketMatch(match.getId(), match.getTeam1Id(), match.getTeam2Id(),
                    match.getNextMatchId(), match.getNextMatchSlot());
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // SETUP
    // ═══════════════════════════════════════════════════════════════════════

    @Test
    void attendanceUsesIndependentFirstTimestampAndCorrectionBeforeFirstMatch() {
        long tournament = createTournament(8);
        var team = createTeams(tournament, 8).get(0);
        var arrived = team.getReadyAt();
        assertThat(arrived).isNotNull();
        var request = new com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest();
        request.setAttended(true);
        request.setHasPaid(false);
        playoffService.updateTeam(team.getId(), request);
        assertThat(team.getReadyAt()).isEqualTo(arrived);
        assertThat(team.getAttended()).isTrue();
        request.setAttended(false);
        playoffService.updateTeam(team.getId(), request);
        teamRepository.flush();
        assertThat(jdbc.sql("SELECT ready_at FROM team_playoff_arrival_time WHERE team_id = :id")
                .param("id", team.getId()).query(java.time.LocalDateTime.class).optional()).isEmpty();
        request.setAttended(true);
        playoffService.updateTeam(team.getId(), request);
        teamRepository.flush();
        assertThat(team.getReadyAt()).isAfterOrEqualTo(arrived);
        assertThat(jdbc.sql("SELECT ready_at FROM team_playoff_arrival_time WHERE team_id = :id")
                .param("id", team.getId()).query(java.time.LocalDateTime.class).single()).isNotNull();
    }

    @Test
    void courtAssignmentMoveAndExplicitCancellationHaveOneStartAndPreserveArrival() {
        long tournament = createTournament(8);
        var teams = createTeams(tournament, 8);
        playoffService.initQualification(tournament, 4);
        var scheduled = tournamentRepository.findById(tournament).orElseThrow().getTeamWaitingStartAt();
        var arrival = teams.get(0).getReadyAt();
        var queued = playoffService.queueQualificationMatch(tournament, teams.get(0).getId(), teams.get(1).getId());
        assertThat(queued.getStartedAt()).isNull();
        playoffService.assignCourtToQueuedMatch(queued.getId(), 1);
        var started = queued.getStartedAt();
        assertThat(started).isNotNull();
        var options = courts.options(queued.getId());
        courts.change(queued.getId(), new PlayoffCourtCommands.Change(options.version(), 2, null, true));
        matchRepository.flush();
        assertThat(queued.getStartedAt()).isEqualTo(started);
        options = courts.options(queued.getId());
        courts.change(queued.getId(), new PlayoffCourtCommands.Change(options.version(), null, null, true));
        matchRepository.flush();
        assertThat(queued.getStartedAt()).isNull();
        assertThat(teams.get(0).getReadyAt()).isEqualTo(arrival);
        assertThat(jdbc.sql("SELECT started_at FROM team_playoff_start_time WHERE match_id = :id")
                .param("id", queued.getId()).query(java.time.LocalDateTime.class).optional()).isEmpty();
        playoffService.assignCourtToQueuedMatch(queued.getId(), 1);
        matchRepository.flush();
        assertThat(queued.getStartedAt()).isAfterOrEqualTo(started);
        var event = tournamentRepository.findById(tournament).orElseThrow();
        event.setHoraInicio(LocalTime.of(23, 0));
        tournamentRepository.saveAndFlush(event);
        assertThat(event.getTeamWaitingPlannedStart()).isEqualTo(scheduled);
    }

    private void cancelUnplayedCourts(long tournament) {
        playoffService.getPlayoffMatches(tournament).stream()
                .filter(match -> !match.isCompleted() && match.getCourtNumber() != null
                        && match.getTeam1Id() != null && match.getTeam2Id() != null)
                .forEach(match -> courts.change(match.getId(),
                        new PlayoffCourtCommands.Change(courts.options(match.getId()).version(), null, null, true)));
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 10, 11, 12, 13, 14, 15})
    void quarterFinalDraftsDoNotStartBeforeGlobalPairingAndCourtAssignment(int count) {
        long tournament = createTournament(count);
        runQualification(tournament, createTeams(tournament, count));
        playoffService.initPlayoff(tournament);
        var quarters = playoffService.getPlayoffMatches(tournament).stream()
                .filter(match -> match.getPlayoffStage() == PlayoffStage.QUARTER_FINAL).toList();
        assertThat(quarters).hasSize(4).allSatisfy(match -> {
            assertThat(match.getCourtNumber()).isNull();
            assertThat(match.getStartedAt()).isNull();
            assertThat(match.getPlayoffPlayStarted()).isNotEqualTo(true);
        });
    }

    @Test
    void changingPresenceAfterFirstGameDoesNotInventHistoricalArrival() {
        long tournament = createTournament(8);
        var teams = createTeams(tournament, 8);
        teams.get(0).setReadyAt(null);
        teamRepository.flush();
        playoffService.createQualificationMatch(tournament, teams.get(0).getId(), teams.get(1).getId(), 1);
        var change = new com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest();
        change.setAttended(false);
        playoffService.updateTeam(teams.get(0).getId(), change);
        change.setAttended(true);
        playoffService.updateTeam(teams.get(0).getId(), change);
        assertThat(teams.get(0).getReadyAt()).isNull();
        var wait = playoffService.qualificationSchedulingState(tournament).teams().stream()
                .filter(team -> team.teamId() == teams.get(0).getId()).findFirst().orElseThrow();
        assertThat(wait.firstSeconds()).isNull();
        assertThat(wait.complete()).isFalse();
    }

    @Test
    void paymentSaveAndAnotherTeamsAttendanceDoNotResetManuallyConfirmedArrival() {
        long tournament = createTournament(8);
        var teams = createTeams(tournament, 8);
        var first = teams.get(0);
        var arrived = first.getReadyAt();
        var rows = registrationRepository.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournament);
        var firstRow = rows.stream().filter(row -> row.getPlayer().getId().equals(first.getPlayer1().getId()))
                .findFirst().orElseThrow();
        var secondRow = rows.stream().filter(row -> row.getPlayer().getId().equals(teams.get(1).getPlayer1().getId()))
                .findFirst().orElseThrow();
        var moneyOnly = new com.padle.core.padelcoreservice.dto.PaymentUpdateDto();
        moneyOnly.setRegistrationId(firstRow.getId());
        moneyOnly.setAttended(Boolean.TRUE.equals(firstRow.getAttended()));
        moneyOnly.setNotes("Правка оплаты без изменения присутствия");
        var anotherArrival = new com.padle.core.padelcoreservice.dto.PaymentUpdateDto();
        anotherArrival.setRegistrationId(secondRow.getId());
        anotherArrival.setAttended(true);
        paymentService.savePaymentManagementData(tournament, List.of(moneyOnly, anotherArrival), 90001L);
        teamRepository.flush();
        var saved = teamRepository.findById(first.getId()).orElseThrow();
        assertThat(saved.getAttended()).isTrue();
        assertThat(saved.getReadyAt()).isCloseTo(arrived,
                org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
        assertThat(saved.getHasPaid()).isFalse();
        assertThat(playoffService.createQualificationMatch(tournament, first.getId(), teams.get(2).getId(), 1)
                .getStartedAt()).isNotNull();
    }

    @Test
    void bulkImportKeepsKnownArrivalAndSavedPresence() {
        long tournament = createTournament(8);
        var oldTeams = createTeams(tournament, 8);
        var firstPlayer = oldTeams.get(0).getPlayer1().getId();
        var partnerPlayer = oldTeams.get(0).getPlayer2().getId();
        var rows = registrationRepository.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournament);
        var first = rows.stream().filter(row -> row.getPlayer().getId().equals(firstPlayer)).findFirst().orElseThrow();
        var partner = rows.stream().filter(row -> row.getPlayer().getId().equals(partnerPlayer)).findFirst().orElseThrow();
        first.setAttended(true);
        partner.setAttended(true);
        registrationRepository.saveAndFlush(first);
        registrationRepository.saveAndFlush(partner);
        var readyAt = first.pairReadyAt(partner);
        teamRepository.deleteAllById(oldTeams.stream().map(TeamState::getId).toList());
        teamRepository.flush();
        playoffService.importFromRegistrations(tournament);
        var imported = teamRepository.findByTournamentId(tournament).stream()
                .filter(team -> team.getPlayer1().getId().equals(firstPlayer)).findFirst().orElseThrow();
        assertThat(imported.getAttended()).isTrue();
        assertThat(imported.getReadyAt()).isCloseTo(readyAt,
                org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
        var presence = new com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest();
        presence.setAttended(true);
        playoffService.updateTeam(imported.getId(), presence);
        assertThat(imported.getReadyAt()).isCloseTo(readyAt,
                org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
    }

    @Test
    void paymentWorkflowImportsPresentPairsAndPreservesNewerManualAttendanceInDatabase() {
        long tournament = createTournament(8);
        var original = createTeams(tournament, 8);
        var selectedPlayers = original.stream().limit(2)
                .flatMap(team -> Stream.of(team.getPlayer1().getId(), team.getPlayer2().getId()))
                .collect(Collectors.toSet());
        var registrations = registrationRepository.findByTournamentId(tournament);
        registrations.forEach(row -> row.setAttended(false));
        registrationRepository.saveAllAndFlush(registrations);
        teamRepository.deleteAllById(original.stream().map(TeamState::getId).toList());
        teamRepository.flush();

        var changes = paymentService.getPaymentManagementData(tournament).stream()
                .filter(row -> selectedPlayers.contains(row.getPlayerId()))
                .map(row -> presenceUpdate(row, true)).toList();
        assertThat(paymentAttendance.save(tournament, changes, 90001L)).isEmpty();
        var included = teamRepository.findByTournamentId(tournament);
        assertThat(included).hasSize(2).allSatisfy(team -> {
            assertThat(team.getAttended()).isTrue();
            assertThat(team.getHasPaid()).isFalse();
            assertThat(team.getReadyAt()).isNotNull();
        });
        var unchangedReadyAt = included.get(1).getReadyAt();
        var staleForm = paymentService.getPaymentManagementData(tournament).stream()
                .map(row -> presenceUpdate(row, Boolean.TRUE.equals(row.getAttended()))).toList();
        var manual = new com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest();
        manual.setAttended(false);
        playoffService.updateTeam(included.get(0).getId(), manual);
        assertThat(paymentAttendance.save(tournament, staleForm, 90001L)).isEmpty();
        teamRepository.flush();
        assertThat(included.get(0).getAttended()).isFalse();
        assertThat(included.get(1).getAttended()).isTrue();
        assertThat(included.get(1).getReadyAt()).isEqualTo(unchangedReadyAt);
        assertThat(registrationRepository.findByTournamentId(tournament).stream()
                .filter(row -> row.getPlayer().getId().equals(included.get(0).getPlayer1().getId())
                        || row.getPlayer().getId().equals(included.get(0).getPlayer2().getId())))
                .allSatisfy(row -> assertThat(row.getAttended()).isFalse());
    }

    private com.padle.core.padelcoreservice.dto.PaymentUpdateDto presenceUpdate(
            com.padle.core.padelcoreservice.dto.PaymentManagementViewDto row, boolean attended) {
        var update = new com.padle.core.padelcoreservice.dto.PaymentUpdateDto();
        update.setRegistrationId(row.getRegistrationId());
        update.setPartnerRow(row.isPartnerRow());
        update.setOriginalPairBookingId(row.getPairBookingId());
        update.setOriginalAttended(Boolean.TRUE.equals(row.getAttended()));
        update.setAttended(attended);
        return update;
    }

    private Long createTournament(int teamCount) {
        String suffix = "T17-" + teamCount + "-" + UUID.randomUUID();

        Club club = clubRepository.save(Club.builder()
                .nombre("Club " + suffix)
                .isActive(true)
                .build());

        Tournament tournament = tournamentRepository.save(Tournament.builder()
                .clubId(club.getId())
                .nombre("Torneo " + suffix)
                .fechaInicio(LocalDate.now().plusDays(7))
                .horaInicio(LocalTime.of(10, 0))
                .generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(com.padle.core.application.tournament.Nivel.C7)
                .tipo(TournamentType.AMERICANO_TEAMS)
                .modalidad(Modalidad.DOBLES)
                .cupoMax(teamCount * 2)
                .precio(BigDecimal.ZERO)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("test@example.com")
                .isActive(true)
                .build());

        return tournament.getId();
    }

    private void assertPublicSnapshotMatchesBracket(long tournamentId) {
        var snapshot=(PublicLiveDtos.Playoff) publicLive.snapshot(tournamentId);
        var exposed=snapshot.rounds().stream().filter(round -> "PLAYOFF".equals(round.phase())).flatMap(round -> round.matches().stream()).toList();
        var entities=matchRepository.findByTournamentIdAndPhase(tournamentId,TournamentPhase.PLAYOFF);
        assertThat(exposed).hasSize(entities.size());
        for(var entity:entities) {
            var match=exposed.stream().filter(row -> row.id().equals(entity.getId())).findFirst().orElseThrow();
            assertThat(match.nextMatchId()).isEqualTo(entity.getNextMatchId());
            assertThat(match.nextSlot()).isEqualTo(entity.getNextMatchSlot());
            assertThat(match.first().teamId()).isEqualTo(entity.getTeam1Id());
            assertThat(match.second().teamId()).isEqualTo(entity.getTeam2Id());
            assertThat(match.firstWinner()).isEqualTo(entity.outcome().firstWinner());
            if (entity.isCompleted()) assertThat(match.firstWinner()).isNotNull();
            assertThat(match.first().games()).isEqualTo(entity.getTeam1Games());
            assertThat(match.second().games()).isEqualTo(entity.getTeam2Games());
        }
    }

    private List<TeamState> createTeams(Long tournamentId, int teamCount) {
        List<TeamState> teams = new ArrayList<>();
        for (int i = 0; i < teamCount; i++) {
            PlayerPadel p1 = createPlayer(tournamentId, i, 1);
            PlayerPadel p2 = createPlayer(tournamentId, i, 2);

            TeamPlayoffAddTeamRequest req = new TeamPlayoffAddTeamRequest();
            req.setPlayer1Id(p1.getId());
            req.setPlayer2Id(p2.getId());
            req.setRegistrationSource("ADMIN_MANUAL");
            req.setHasPaid(true);
            req.setAttended(true);

            teams.add(playoffService.addTeam(tournamentId, req));
        }
        return teams;
    }

    private PlayerPadel createPlayer(Long tournamentId, int teamIndex, int slot) {
        String suffix = tournamentId + "-" + teamIndex + "-" + slot;
        return playerRepository.save(PlayerPadel.builder()
                .nombre("T17")
                .apellido("Player" + suffix)
                .email("t17-" + suffix + "@example.com")
                .passwordHash("$2b$12$test")
                .activo(true)
                .emailConfirmado(true)
                .oauth2User(false)
                .preferredLocale("es")
                .nivelJugador(Nivel.C9)
                .build());
    }

    // ═══════════════════════════════════════════════════════════════════════
    // КВАЛИФИКАЦИЯ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Прогоняет квалификацию через реальный court-driven механизм: сначала попарно
     * назначает всех "нетронутых" команд (оставляя, при нечётном N, одну "дополнительную"),
     * затем следует предложениям {@link TeamPlayoffService#suggestSecondRoundPairings}
     * до тех пор, пока каждая команда не сыграет ровно 2 матча.
     */
    private void runQualification(Long tournamentId, List<TeamState> teams) {
        playoffService.initQualification(tournamentId, 8);

        List<AmericanoTeamDto> available = new ArrayList<>(
                playoffService.getAvailableTeamsForQualification(tournamentId));
        int matchIndex = 0;
        while (available.size() >= 2) {
            AmericanoTeamDto a = available.remove(0);
            AmericanoTeamDto b = available.remove(0);
            createAndCompleteQualMatch(tournamentId, a.getId(), b.getId(), matchIndex++);
        }

        int guard = 0;
        while (!allTeamsHaveTwoQualMatches(tournamentId, teams) && guard++ < teams.size() * 2) {
            List<AmericanoMatchSuggestionDto> suggestions = playoffService.suggestSecondRoundPairings(tournamentId);
            if (suggestions.isEmpty()) {
                break;
            }
            for (AmericanoMatchSuggestionDto s : suggestions) {
                createAndCompleteQualMatch(tournamentId, s.getTeam1().getId(), s.getTeam2().getId(), matchIndex++);
            }
        }
    }

    private void createAndCompleteQualMatch(Long tournamentId, Long team1Id, Long team2Id, int matchIndex) {
        var match = playoffService.createQualificationMatch(tournamentId, team1Id, team2Id, 1);
        int loserGames = matchIndex % 6;
        playoffService.submitQualResult(match.getId(), 6, loserGames);
    }

    private boolean allTeamsHaveTwoQualMatches(Long tournamentId, List<TeamState> teams) {
        Map<Long, Long> completedByTeam = countCompletedMatchesByTeam(
                matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION));
        return teams.stream().allMatch(t -> completedByTeam.getOrDefault(t.getId(), 0L) == 2);
    }

    private void assertEachTeamPlayedExactlyTwoQualMatches(Long tournamentId, List<TeamState> teams) {
        Map<Long, Long> completedByTeam = countCompletedMatchesByTeam(
                matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION));
        for (TeamState team : teams) {
            assertThat(completedByTeam.getOrDefault(team.getId(), 0L))
                    .as("team %d played exactly 2 qualification matches", team.getId())
                    .isEqualTo(2L);
        }
    }

    /** Структурная гарантия: победитель-к-победителю/проигравший-к-проигравшему не может повторить пару 1-го тура. */
    private void assertNoRematchesWithinQualification(Long tournamentId) {
        List<AmericanoMatch> qualMatches = matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION);
        Set<String> seenPairs = new HashSet<>();
        for (AmericanoMatch m : qualMatches) {
            String key = pairKey(m.getTeam1Id(), m.getTeam2Id());
            assertThat(seenPairs).as("no repeated pairing within qualification").doesNotContain(key);
            seenPairs.add(key);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ПЛЕЙ-ОФФ
    // ═══════════════════════════════════════════════════════════════════════

    /** Число напрямую посеянных команд и play-in-матчей точно соответствует таблице PlayoffFormat. */
    private void assertQuarterFinalSeedingMatchesSpecTable(Long tournamentId, int teamCount) {
        List<AmericanoMatch> qfMatches = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.QUARTER_FINAL);
        assertThat(qfMatches).hasSize(4);

        List<AmericanoMatch> playInMatches = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.ROUND_OF_16);
        assertThat(playInMatches).hasSize(PlayoffFormat.playInTeams(teamCount) / 2);
        var playInIds = playInMatches.stream().flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id())).collect(Collectors.toSet());
        var expectedDirect = playoffService.getQualRanking(tournamentId).getRanking().stream()
                .limit(PlayoffFormat.directToQuarterFinal(teamCount)).map(AmericanoTeamDto::getId).collect(Collectors.toSet());
        assertThat(playInIds.stream().anyMatch(expectedDirect::contains)).isFalse();
        assertThat(playInIds.size() + expectedDirect.size()).isEqualTo(teamCount);
    }

    /** Раз за разом доигрывает все текущие IN_PROGRESS матчи плей-офф (play-in → QF → SF → Final), пока турнир не завершится. */
    private void playThroughPlayoff(Long tournamentId) {
        int guard = 0;
        while (guard++ < 20) {
            for (var draft : playoffService.getPlayoffMatches(tournamentId)) {
                if (draft.getStatus() == com.padle.core.application.conduct.americano.AmericanoRoundStatus.PENDING
                        && draft.getTeam1Id() != null && draft.getTeam2Id() != null) {
                    playoffService.confirmPlayoffPair(draft.getId(), false, null);
                }
            }
            for (var queued : playoffService.getQueue(tournamentId)) {
                var occupied = playoffService.getActiveMatches(tournamentId).stream().map(Match::getCourtNumber).collect(Collectors.toSet());
                var free = java.util.stream.IntStream.rangeClosed(1, playoffService.getConfiguredCourts(tournamentId))
                        .filter(c -> !occupied.contains(c)).findFirst();
                if (free.isPresent()) playoffService.assignCourtToQueuedMatch(queued.getId(), free.getAsInt());
            }
            List<Long> inProgressIds = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                    .stream()
                    .filter(AmericanoMatch::isInProgress)
                    .filter(m -> m.getPlayoffStage() != null)
                    .map(AmericanoMatch::getId)
                    .toList();
            if (inProgressIds.isEmpty()) {
                break;
            }
            for (Long matchId : inProgressIds) {
                playoffService.submitPlayoffResult(matchId, 6, 3);
            }
        }
    }

    /**
     * Если в итоговой сетке плей-офф встретились две команды, уже игравшие друг с другом
     * в квалификации, это допустимо только как задокументированное исключение — в логах
     * должно быть явное предупреждение о неизбежном/непредотвращённом рематче.
     */
    private void assertNoUnexplainedRematchesInPlayoff(Long tournamentId) {
        Map<Long, Set<Long>> qualOpponents = buildOpponentsMap(
                matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION));

        List<AmericanoMatch> playoffMatches = matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF)
                .stream()
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .toList();

        boolean anyRematch = playoffMatches.stream()
                .anyMatch(m -> qualOpponents.getOrDefault(m.getTeam1Id(), Set.of()).contains(m.getTeam2Id()));

        if (anyRematch) {
            boolean warned = logAppender.list.stream()
                    .anyMatch(event -> event.getLevel().toString().equals("WARN")
                            && (event.getFormattedMessage().contains("revancha") || event.getFormattedMessage().contains("already played") || event.getFormattedMessage().contains("rematch") || event.getFormattedMessage().contains("повтор")));
            assertThat(warned)
                    .as("a rematch occurred in the playoff bracket without a corresponding WARN log")
                    .isTrue();
        }
    }

    private void assertChampionAndRunnerUpDetermined(Long tournamentId) {
        List<AmericanoTeam> finalTeams = teamRepository.findByTournamentId(tournamentId);

        long champions = finalTeams.stream().filter(t -> Integer.valueOf(1).equals(t.getCurrentPosition())).count();
        long runnersUp = finalTeams.stream().filter(t -> Integer.valueOf(2).equals(t.getCurrentPosition())).count();
        assertThat(champions).as("exactly one champion").isEqualTo(1);
        assertThat(runnersUp).as("exactly one runner-up").isEqualTo(1);

        Tournament tournament = tournamentRepository.findById(tournamentId).orElseThrow();
        assertThat(tournament.getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
    }

    /**
     * Колонка «Ситуация» показывает не просто общий статус «Выбыла», а этап плей-офф,
     * на котором команда закончила турнир — проверяет, что {@code eliminatedStage} в DTO совпадает
     * с этапом последнего сыгранного командой матча плей-офф и является реальным довфинальным этапом.
     */
    private void assertEliminatedTeamsExposeCorrectStage(Long tournamentId, List<TeamState> teams) {
        List<AmericanoTeamDto> ranking = playoffService.getQualRanking(tournamentId).getRanking();
        List<AmericanoMatch> playoffMatches = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream()
                .filter(m -> m.getPlayoffStage() != null)
                .toList();

        boolean anyEliminated = false;
        for (TeamState team : teams) {
            AmericanoTeamDto dto = ranking.stream()
                    .filter(t -> t.getId().equals(team.getId()))
                    .findFirst().orElseThrow();
            if (!"ELIMINATED".equals(dto.getTournamentStatus())) {
                continue;
            }
            anyEliminated = true;

            List<AmericanoMatch> lostPlayoffMatches = playoffMatches.stream()
                    .filter(m -> team.getId().equals(m.getTeam1Id()) || team.getId().equals(m.getTeam2Id()))
                    .filter(AmericanoMatch::isCompleted)
                    .filter(m -> team.getId().equals(m.getTeam1Id())
                            ? m.getTeam1Games() < m.getTeam2Games() : m.getTeam2Games() < m.getTeam1Games())
                    .toList();

            assertThat(lostPlayoffMatches)
                    .as("team %d has exactly one playoff loss", team.getId())
                    .singleElement().satisfies(lost -> assertThat(dto.getEliminatedStage())
                            .as("eliminatedStage for team %d matches its losing playoff match", team.getId())
                            .isEqualTo(lost.getPlayoffStage().name()));
            assertThat(dto.getEliminatedStage())
                    .as("eliminatedStage for team %d is a real pre-final playoff stage", team.getId())
                    .isIn("ROUND_OF_16", "QUARTER_FINAL", "SEMI_FINAL");
        }
        assertThat(anyEliminated).as("at least one team was eliminated in this bracket size").isTrue();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УТИЛИТЫ
    // ═══════════════════════════════════════════════════════════════════════

    private Map<Long, Long> countCompletedMatchesByTeam(List<AmericanoMatch> matches) {
        Map<Long, Long> result = new HashMap<>();
        for (AmericanoMatch m : matches) {
            if (!m.isCompleted()) continue;
            result.merge(m.getTeam1Id(), 1L, Long::sum);
            result.merge(m.getTeam2Id(), 1L, Long::sum);
        }
        return result;
    }

    private Map<Long, Set<Long>> buildOpponentsMap(List<AmericanoMatch> matches) {
        Map<Long, Set<Long>> opponents = new HashMap<>();
        for (AmericanoMatch m : matches) {
            if (!m.isCompleted() || m.getTeam1Id() == null || m.getTeam2Id() == null) continue;
            opponents.computeIfAbsent(m.getTeam1Id(), k -> new HashSet<>()).add(m.getTeam2Id());
            opponents.computeIfAbsent(m.getTeam2Id(), k -> new HashSet<>()).add(m.getTeam1Id());
        }
        return opponents;
    }

    private String pairKey(Long a, Long b) {
        return a < b ? a + ":" + b : b + ":" + a;
    }
}
