package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.web.conduct.kingofcourt.CourtDTO;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import com.padle.core.padelcoreservice.dto.WebSocketMessage;
import com.padle.core.web.live.PublicLiveDtos.Invalidation;
import com.padle.core.padelcoreservice.dto.americano.RankingCriteria;
import com.padle.core.padelcoreservice.service.conduct.AdditionalPointsService.Change;
import com.padle.core.padelcoreservice.dto.americano.AmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.application.conduct.playoff.PlayoffCourtCommands;
import com.padle.core.web.conduct.playoff.PlayoffCourts;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key"
})
@Transactional
class TournamentConductHistoryIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private TournamentConductHistory history;
    @Autowired private AdditionalPointsService points;
    @Autowired private JdbcClient jdbc;
    @Autowired private KingOfCourtService kingOfCourt;
    @Autowired private AmericanoService americano;
    @Autowired private TeamPlayoffService playoff;
    @Autowired private PlayoffCourts courts;
    @Autowired private TeamAmericanoService teamAmericano;
    @Autowired private ClubRepository clubs;
    @Autowired private TournamentRepository tournaments;
    @Autowired private PlayerRepository players;
    @Autowired private TournamentRegistrationRepository registrations;
    @Autowired private AmericanoTeamRepository teams;
    @Autowired private EntityManager entityManager;
    @MockitoBean private SimpMessagingTemplate broker;

    private final Owner owner = Owner.builder().id(90001L).firstName("Test").role(OwnerRole.SUPER_ADMIN).build();

    @Test
    void additionalPointsKeepKingMatchAndCourtBonusSeparateAcrossCorrectionsAndRestore() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 0).getId();
        long player = kingOfCourt.getCurrentState(king).getCourts().get(0).getTeams().get(0).getPlayers().get(0).getId();
        long other = kingOfCourt.getCurrentState(king).getCourts().get(0).getTeams().get(1).getPlayers().get(0).getId();
        jdbc.sql("""
                UPDATE king_of_court_player_stats_db SET total_points = -10
                WHERE tournament_king_id = :king AND player_id = :player
                """).param("king", king).param("player", player).update();
        entityManager.clear();
        var legacy = kingPlayer(king, player);
        assertThat(legacy.getMatchPoints()).isZero();
        assertThat(legacy.getAdditionalPoints().total()).isEqualTo(-10);
        assertThat(legacy.getTotalPoints()).isEqualTo(-10);
        var legacyEntry = points.editor(event, false, owner).entries().get(0);

        points.add(event, false, new Change(player, 1, 5, "Private note"), owner);
        assertThat(kingPlayer(king, player).getTotalPoints()).isEqualTo(-5);
        long initialAdjustment = version(event, ConductAction.ADD_POINTS);
        var editId = points.editor(event, false, owner).entries().stream()
                .filter(entry -> entry.delta() == 5).findFirst().orElseThrow().id();
        points.edit(event, false, editId, new Change(other, 1, 3, "Corrected"), owner);
        assertThat(kingPlayer(king, player).getAdditionalPoints().total()).isEqualTo(-10);
        assertThat(kingPlayer(king, other).getAdditionalPoints().total()).isEqualTo(3);

        score(king, 12, 9);
        var scored = kingPlayer(king, player);
        assertThat(scored.getMatchPoints()).isEqualTo(12);
        assertThat(scored.getBonusPoints()).isEqualTo(3);
        assertThat(scored.getTotalPoints()).isEqualTo(5);
        kingOfCourt.resetRound(kingOfCourt.getCurrentState(king).getCurrentRoundId());
        assertThat(kingPlayer(king, player).getTotalPoints()).isEqualTo(-10);
        assertThat(kingPlayer(king, other).getAdditionalPoints().total()).isEqualTo(3);

        restore(event, initialAdjustment);
        assertThat(kingPlayer(king, player).getAdditionalPoints().total()).isEqualTo(-5);
        assertThat(kingPlayer(king, other).getAdditionalPoints().total()).isZero();

        jdbc.sql("UPDATE tournament_conduct_history SET snapshot = snapshot - 'tournament_additional_points' WHERE id = :id")
                .param("id", initialAdjustment).update();
        restore(event, initialAdjustment);
        assertThat(kingPlayer(king, player).getAdditionalPoints().total()).isEqualTo(-10);
        assertThat(kingPlayer(king, player).getTotalPoints()).isEqualTo(-10);
        points.add(event, false, new Change(player, 1, 5, ""), owner);
        score(king, 12, 9);
        kingOfCourt.finishTournament(king);
        points.cancel(event, true, legacyEntry.id(), owner);
        assertThat(kingOfCourt.getCurrentState(king).getIsFinished()).isTrue();
        assertThat(kingPlayer(king, player).getTotalPoints()).isEqualTo(20);
        assertThat(points.editor(event, true, owner).history())
                .anySatisfy(entry -> assertThat(entry.action()).isEqualTo("CANCEL_POINTS"));
        assertThatThrownBy(() -> points.editor(event, false, owner)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void americanoUsesAdjustedScoreAtItsExistingPositionInTheRanking() {
        long event = event(TournamentType.AMERICANO, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        tournaments.findById(event).orElseThrow().setEstado(TournamentStatus.CERRADO);
        americano.initializeAmericanoTournament(event,
                AmericanoConfigDto.builder().courts(1).totalRounds(2).pointsPerMatch(21).build(), owner);
        var firstRound = americano.getRounds(event).get(0);
        var match = americano.getMatchesByRound(firstRound.getId()).get(0);
        americano.submitMatchResult(result(match.getId(), 12), owner);
        long player = match.getTeam2Player1Id();
        jdbc.sql("UPDATE americano_players_db SET total_score = points_scored - 10 WHERE tournament_id = :id AND player_id = :player")
                .param("id", event).param("player", player).update();
        entityManager.clear();
        points.add(event, false, new Change(player, 1, 20, ""), owner);

        var byScore = americano.getRankingWithDetails(event, RankingCriteria.builder().sortBy("score").build());
        var byWins = americano.getRankingWithDetails(event, RankingCriteria.builder().sortBy("wins").build());
        assertThat(byScore.getRanking().get(0).getPlayerId()).isEqualTo(player);
        assertThat(byScore.getRanking().get(0).getMatchPoints()).isEqualTo(9);
        assertThat(byScore.getRanking().get(0).getTotalScore()).isEqualTo(19);
        assertThat(byScore.getRanking().get(0).getAdditionalPoints().total()).isEqualTo(10);
        assertThat(byWins.getRanking().get(0).getMatchesWon()).isEqualTo(1);
    }

    @Test
    void kingResultRejectsIncompleteDuplicateForeignAndUnassignedWinnersInAutomaticMode() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 0).getId();
        var state = kingOfCourt.getCurrentState(king);
        var court = state.getCourts().get(0);
        var first = court.getTeams().get(0).getPlayers();
        var second = court.getTeams().get(1).getPlayers();
        long a = first.get(0).getId(), b = first.get(1).getId();
        long c = second.get(0).getId(), d = second.get(1).getId();
        long outsider = player().getId();

        assertThatThrownBy(() -> kingOfCourt.saveMatchResult(state.getCurrentRoundId(), 1,
                List.of(a, c), List.of(b, d), 12, 9, true)).hasMessage("koc.admin.error_assigned_pair");
        assertThatThrownBy(() -> kingOfCourt.saveMatchResult(state.getCurrentRoundId(), 1,
                List.of(a, a), List.of(b, d), 12, 9, false)).hasMessage("koc.admin.error_same_winners");
        assertThatThrownBy(() -> kingOfCourt.saveMatchResult(state.getCurrentRoundId(), 1,
                List.of(a, outsider), List.of(b, d), 12, 9, false)).hasMessage("koc.admin.error_match_players");
        assertThatThrownBy(() -> kingOfCourt.saveMatchResult(state.getCurrentRoundId(), 1,
                List.of(a), List.of(b, d), 12, 9, true)).hasMessage("koc.admin.error_match_players");
        assertThat(kingOfCourt.getCurrentState(king).getHistory()).isEmpty();
    }

    @Test
    void kingResultCanBeCorrectedToManualPairWithoutDuplicatingStatsOrAdditionalPoints() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 0).getId();
        var state = kingOfCourt.getCurrentState(king);
        var court = state.getCourts().get(0);
        var first = court.getTeams().get(0).getPlayers();
        var second = court.getTeams().get(1).getPlayers();
        long a = first.get(0).getId(), b = first.get(1).getId();
        long c = second.get(0).getId(), d = second.get(1).getId();
        points.add(event, false, new Change(c, 0, 4, ""), owner);
        kingOfCourt.saveMatchResult(state.getCurrentRoundId(), 1, List.of(a, b), List.of(c, d), 12, 9, true);
        long resultId = kingOfCourt.getCurrentState(king).getCourts().get(0).getResult().getId();
        kingOfCourt.updateMatchResult(resultId, 1, List.of(a, c), List.of(b, d), 14, 7, false);
        kingOfCourt.updateMatchResult(resultId, 1, List.of(a, c), List.of(b, d), 14, 7, false);

        var corrected = kingOfCourt.getCurrentState(king);
        assertThat(corrected.getCourts().get(0).getResult().getWinners()).containsExactly(a, c);
        assertThat(corrected.getHistory()).hasSize(1);
        var movedWinner = kingPlayer(king, c);
        assertThat(movedWinner.getWins()).isEqualTo(1);
        assertThat(movedWinner.getMatchPoints()).isEqualTo(14);
        assertThat(movedWinner.getBonusPoints()).isEqualTo(3);
        assertThat(movedWinner.getAdditionalPoints().total()).isEqualTo(4);
        assertThat(movedWinner.getTotalPoints()).isEqualTo(21);
        assertThat(kingPlayer(king, b).getWins()).isZero();
        assertThat(kingPlayer(king, b).getMatchPoints()).isEqualTo(7);
        assertThatThrownBy(() -> kingOfCourt.updateMatchResult(resultId, 1,
                List.of(a, c), List.of(b, d), 16, 8, true)).hasMessage("koc.admin.error_assigned_pair");
    }

    private PlayerStatsDTO kingPlayer(long king, long player) {
        return kingOfCourt.getRanking(king).stream().filter(entry -> entry.getPlayerId() == player)
                .findFirst().orElseThrow();
    }

    @Test
    void kingResetKeepsEarlierResultsAndCanRestoreSecondRoundAndRestart() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 1).getId();
        assertThat(kingOfCourt.initializeTournament(owner, event, 1, 1).getId()).isEqualTo(king);

        score(king, 12, 9);
        KingOfCourtStateDTO first = kingOfCourt.getCurrentState(king);
        kingOfCourt.nextRound(king);
        score(king, 14, 7);
        score(king, 14, 7);
        KingOfCourtStateDTO second = kingOfCourt.getCurrentState(king);

        kingOfCourt.resetRound(second.getCurrentRoundId());
        entityManager.clear();
        KingOfCourtStateDTO reset = kingOfCourt.getCurrentState(king);
        assertThat(reset.getCurrentRoundId()).isEqualTo(second.getCurrentRoundId());
        assertThat(reset.getHistory()).isEqualTo(first.getHistory());
        assertThat(reset.getRanking()).usingRecursiveComparison()
                .ignoringFields("rank").ignoringCollectionOrder().isEqualTo(first.getRanking());
        assertThat(reset.getCourts().get(0).getTeams()).isEqualTo(second.getCourts().get(0).getTeams());
        assertThat(reset.getCourts().get(0).getResult()).isNull();

        restore(event, version(event, ConductAction.CHECKPOINT_RESET_ROUND));
        assertThat(kingOfCourt.getCurrentState(king)).usingRecursiveComparison()
                .isEqualTo(second);
        kingOfCourt.finishTournament(king);
        kingOfCourt.resetTournament(king);
        long replacement = kingOfCourt.initializeTournament(owner, event, 1, 1).getId();
        assertThat(replacement).isNotEqualTo(king);
        restore(event, version(event, ConductAction.CHECKPOINT_RESTART));
        assertThat(kingOfCourt.getCurrentState(king).getIsFinished()).isTrue();
        assertThat(kingOfCourt.getCurrentState(king).getHistory()).isEqualTo(second.getHistory());
        assertThat(history.list(event, owner)).extracting(Version::action)
                .contains(ConductAction.RESET_ROUND, ConductAction.CHECKPOINT_RESTORE,
                        ConductAction.FINISH, ConductAction.RESTART, ConductAction.RESTORE);
    }

    @Test
    void kingHttpReadRoutesKeepStateRankingHistoryAndAccess() throws Exception {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 0).getId();
        long player = kingOfCourt.getCurrentState(king).getCourts().get(0).getTeams().get(0).getPlayers().get(0).getId();
        score(king, 12, 9);
        String path = "/api/king-of-court/tournaments/" + king;
        String debug = "/api/king-of-court/debug/tournaments/" + king + "/check-players";

        mvc.perform(get(path + "/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tournamentId").value(event))
                .andExpect(jsonPath("$.kingId").value(king))
                .andExpect(jsonPath("$.conductVersion").value(history.revision(event)))
                .andExpect(jsonPath("$.courts[0].result.winnersScore").value(12));
        mvc.perform(get(path + "/ranking"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].playerPlayingSide").doesNotHaveJsonPath());
        mvc.perform(get(path + "/players/" + player + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].winnersScore").value(12));
        mvc.perform(get("/api/king-of-court/ping"))
                .andExpect(status().isOk()).andExpect(content().string("pong"));
        mvc.perform(get(debug).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        mvc.perform(get(debug).with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rawPlayerStats[0][1]").value(king))
                .andExpect(jsonPath("$.state.kingId").value(king));
        mvc.perform(post(path + "/rollback").with(user(owner)).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(kingOfCourt.getCurrentState(king).getHistory()).hasSize(1);
    }

    @Test
    void kingHttpCommandsRetainCsrfAuthorizationAndLocalizedConflicts() throws Exception {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        String initialize = "/api/king-of-court/tournaments/" + event + "/initialize";
        mvc.perform(post(initialize).with(user(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maxCourts":1,"calibrationRounds":0}
                                """))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        long king = kingOfCourt.initializeTournament(owner, event, 1, 0).getId();
        mvc.perform(post(initialize).with(user(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maxCourts":1,"calibrationRounds":0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(king))
                .andExpect(jsonPath("$.tournament.id").value(event));
        var state = kingOfCourt.getCurrentState(king);
        var teams = state.getCourts().get(0).getTeams();
        var first = teams.get(0).getPlayers();
        var second = teams.get(1).getPlayers();
        mvc.perform(post("/api/king-of-court/matches/result").with(user(owner)).with(csrf())
                        .locale(Locale.forLanguageTag("es")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roundId":%d,"courtNumber":1,"winners":[%d,%d],"losers":[%d,%d],
                                 "winnersScore":12,"losersScore":9,"manualWinners":false}
                                """.formatted(state.getCurrentRoundId(), first.get(0).getId(), second.get(0).getId(),
                                first.get(1).getId(), second.get(1).getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("En el modo por asignación, los ganadores deben ser compañeros asignados."));

        var foreignOwner = Owner.builder().id(90002L).email("foreign@example.test").role(OwnerRole.CLUB_ADMIN).clubId(-1L).build();
        mvc.perform(post("/api/king-of-court/tournaments/{kingId}/next-round", king)
                        .with(user(foreignOwner)).with(csrf()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        assertThat(kingOfCourt.getCurrentState(king).getHistory()).isEmpty();
    }

    @Test
    void kingResultSavesHistoryAndPublishesOrderedNotificationsOnlyOnCommit() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        long king = kingOfCourt.initializeTournament(owner, event, 1, 1).getId();
        TestTransaction.flagForCommit();
        TestTransaction.end();
        clearInvocations(broker);

        var before = kingOfCourt.getCurrentState(king);
        long revision = history.revision(event);

        TestTransaction.start();
        score(king, 12, 9);
        assertThat(history.revision(event)).isGreaterThan(revision);
        assertThat(kingOfCourt.getCurrentState(king).getCourts().get(0).getResult()).isNotNull();
        verifyNoInteractions(broker);
        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertThat(kingOfCourt.getCurrentState(king)).usingRecursiveComparison().isEqualTo(before);
        assertThat(history.revision(event)).isEqualTo(revision);
        verifyNoInteractions(broker);

        TestTransaction.start();
        score(king, 12, 9);
        verifyNoInteractions(broker);
        TestTransaction.flagForCommit();
        TestTransaction.end();

        var messages = ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(broker, times(3)).convertAndSend(eq("/topic/tournament/" + king), messages.capture());
        assertThat(messages.getAllValues()).extracting(WebSocketMessage::getType)
                .containsExactly("RESULT_SAVED", "ROUND_COMPLETED", "STATE_UPDATED");
        verify(broker).convertAndSend("/topic/public/live/" + event, new Invalidation(event, "CHANGED"));
    }

    @Test
    void individualAmericanoRestoresTheRoundScoreAndStandingsTogether() {
        long event = event(TournamentType.AMERICANO, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        tournaments.findById(event).orElseThrow().setEstado(TournamentStatus.CERRADO);
        americano.initializeAmericanoTournament(event,
                AmericanoConfigDto.builder().courts(1).totalRounds(2).pointsPerMatch(21).build(), owner);
        var round = americano.getRounds(event).get(0);
        long match = americano.getMatchesByRound(round.getId()).get(0).getId();
        americano.submitMatchResult(result(match, 12), owner);
        long original = version(event, ConductAction.RESULT);
        var originalRanking = americano.getRanking(event, "totalScore", "desc");
        americano.submitMatchResult(result(match, 16), owner);
        assertThat(americano.getMatch(match).getTeam1Score()).isEqualTo(16);

        restore(event, original);
        assertThat(americano.getMatch(match).getTeam1Score()).isEqualTo(12);
        assertThat(americano.getRanking(event, "totalScore", "desc")).usingRecursiveComparison()
                .ignoringCollectionOrder().isEqualTo(originalRanking);
    }

    @Test
    void roundRobinAmericanoRestoresThePairsAndResult() {
        long eventId = event(TournamentType.AMERICANO, Modalidad.DOBLES, 4);
        Tournament event = tournaments.findById(eventId).orElseThrow();
        event.setEstado(TournamentStatus.CERRADO);
        for (int i = 0; i < 2; i++) {
            PlayerPadel first = player();
            PlayerPadel second = player();
            for (PlayerPadel player : List.of(first, second)) {
                registrations.save(TournamentRegistration.builder().tournament(event).player(player)
                        .status(RegistrationStatus.CONFIRMED).isDoubleRegistration(true)
                        .mainPlayerId(first.getId()).position(i + 1).build());
            }
        }
        var config = new TeamAmericanoConfigDto();
        config.setCourts(1);
        config.setPointsPerMatch(21);
        teamAmericano.initialize(eventId, config);
        var first = americano.getMatches(eventId).get(0);
        teamAmericano.submitMatchResult(first.getId(), 13, 8);
        long original = version(eventId, ConductAction.RESULT);
        teamAmericano.submitMatchResult(first.getId(), 16, 5);

        restore(eventId, original);
        assertThat(americano.getMatches(eventId)).singleElement().satisfies(match -> {
            assertThat(match.getId()).isEqualTo(first.getId());
            assertThat(match.getTeam1Score()).isEqualTo(13);
            assertThat(match.getCourtNumber()).isEqualTo(first.getCourtNumber());
        });
        assertThat(teams.findByTournamentId(eventId)).hasSize(2);
    }

    @Test
    void teamPlayoffRestoresTheQueueCourtAndStatisticsWithoutRollingBackPaymentFlag() {
        long event = event(TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES, 4);
        var first = addTeam(event);
        var second = addTeam(event);
        var match = playoff.queueQualificationMatch(event, first.getId(), second.getId(), true, "Двухкомандный сценарий проверки очереди и истории");
        long queued = version(event, ConductAction.QUEUE_MATCH);
        assertThat(history.list(event, owner)).filteredOn(item -> item.id() == queued)
                .singleElement().satisfies(item -> {
                    assertThat(item.subjectId()).isEqualTo(match.getId());
                    assertThat(item.roundNumber()).isEqualTo(match.getRound().getRoundNumber());
                    assertThat(item.courtNumber()).isNull();
                    assertThat(item.stage()).isEqualTo("QUALIFICATION");
                });
        playoff.assignCourtToQueuedMatch(match.getId(), 1);
        playoff.submitQualResult(match.getId(), 6, 3);
        var paidTeam = teams.findById(first.getId()).orElseThrow();
        paidTeam.setHasPaid(true);
        teams.saveAndFlush(paidTeam);

        restore(event, queued);
        assertThat(playoff.getQueue(event)).singleElement().satisfies(item -> {
            assertThat(item.getId()).isEqualTo(match.getId());
            assertThat(item.getCourtNumber()).isNull();
            assertThat(item.getTeam1Games()).isNull();
        });
        var restoredTeam = teams.findById(first.getId()).orElseThrow();
        assertThat(restoredTeam.getHasPaid()).isTrue();
        assertThat(restoredTeam.getMatchesPlayed()).isZero();
        playoff.assignCourtToQueuedMatch(match.getId(), 1);
        playoff.submitQualResult(match.getId(), 6, 3);
        assertThat(playoff.getQueue(event)).isEmpty();
    }

    @Test
    void courtChangePublishesOneUpdateOnlyWhenTheTransactionCommits() {
        long event = event(TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES, 4);
        var first = addTeam(event);
        var second = addTeam(event);
        var match = playoff.queueQualificationMatch(event, first.getId(), second.getId(), true,
                "Две пары для проверки доставки смены корта");
        TestTransaction.flagForCommit();
        TestTransaction.end();
        clearInvocations(broker);

        var change = new PlayoffCourtCommands.Change(courts.options(match.getId()).version(), 1, null, true);
        TestTransaction.start();
        courts.change(match.getId(), change);
        verifyNoInteractions(broker);
        TestTransaction.flagForRollback();
        TestTransaction.end();
        verifyNoInteractions(broker);
        assertThat(courts.options(match.getId()).match().getCourtNumber()).isNull();

        TestTransaction.start();
        courts.change(match.getId(), change);
        verifyNoInteractions(broker);
        TestTransaction.flagForCommit();
        TestTransaction.end();
        verify(broker).convertAndSend(eq("/topic/team-playoff/" + event),
                argThat((WebSocketMessage message) -> message.getType().equals("MATCH_UPDATED")
                        && message.getTournamentId().equals(event)));
        verify(broker).convertAndSend("/topic/public/live/" + event, new Invalidation(event, "CHANGED"));
    }

    @Test
    void teamPlayoffRestorePublishesBothTopicsOnlyAfterCommit() {
        long event = event(TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES, 4);
        var first = addTeam(event);
        var second = addTeam(event);
        var match = playoff.queueQualificationMatch(event, first.getId(), second.getId(), true, "Двухкомандный сценарий проверки очереди и истории");
        long queued = version(event, ConductAction.QUEUE_MATCH);
        playoff.assignCourtToQueuedMatch(match.getId(), 1);
        playoff.submitQualResult(match.getId(), 6, 3);

        restore(event, queued);
        assertThat(playoff.getQueue(event)).singleElement()
                .satisfies(restored -> assertThat(restored.getTeam1Games()).isNull());
        verifyNoInteractions(broker);

        TestTransaction.flagForCommit();
        TestTransaction.end();

        verify(broker).convertAndSend(eq("/topic/team-playoff/" + event),
                argThat((WebSocketMessage message) -> message.getType().equals("STATE_UPDATED")
                        && message.getTournamentId().equals(event) && message.getData() == null));
        verify(broker).convertAndSend("/topic/public/live/" + event, new Invalidation(event, "CHANGED"));
    }

    @Test
    void rolledBackTeamPlayoffRestoreDoesNotPublishEitherTopic() {
        long event = event(TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES, 4);
        var first = addTeam(event);
        var second = addTeam(event);
        var match = playoff.queueQualificationMatch(event, first.getId(), second.getId(), true, "Двухкомандный сценарий проверки очереди и истории");
        long queued = version(event, ConductAction.QUEUE_MATCH);
        playoff.assignCourtToQueuedMatch(match.getId(), 1);
        TestTransaction.flagForCommit();
        TestTransaction.end();
        clearInvocations(broker);

        var versions = history.list(event, owner);
        TestTransaction.start();
        restore(event, queued);
        assertThat(playoff.getQueue(event)).singleElement().satisfies(row -> assertThat(row.getId()).isEqualTo(match.getId()));
        assertThat(history.list(event, owner)).hasSize(versions.size() + 2);
        verifyNoInteractions(broker);

        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertThat(history.list(event, owner)).isEqualTo(versions);
        assertThat(playoff.getQueue(event)).isEmpty();
        assertThat(jdbc.sql("SELECT court_number FROM americano_matches_db WHERE id = :id")
                .param("id", match.getId()).query(Integer.class).single()).isEqualTo(1);
        verifyNoInteractions(broker);
    }

    @Test
    void changedRegistrationBlocksRestoreAndOtherClubsCannotReadHistory() {
        long event = event(TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL, 4);
        registerFourPlayers(event);
        kingOfCourt.initializeTournament(owner, event, 1, 1);
        long version = version(event, ConductAction.START);
        var registration = registrations.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(event).get(0);
        registration.setStatus(RegistrationStatus.CANCELLED);
        registrations.saveAndFlush(registration);

        assertThat(history.preview(event, version, owner).registrationsChanged()).isTrue();
        assertThatThrownBy(() -> restore(event, version)).hasMessage("conduct.history.roster_changed");
        Owner otherClub = Owner.builder().id(90002L).role(OwnerRole.CLUB_ADMIN).clubId(-1L).build();
        assertThatThrownBy(() -> history.list(event, otherClub)).isInstanceOf(AccessDeniedException.class);
    }

    private long event(TournamentType type, Modalidad modality, int capacity) {
        Club club = clubs.save(Club.builder().nombre("Club " + UUID.randomUUID()).isActive(true).build());
        return tournaments.save(Tournament.builder().clubId(club.getId()).nombre("Conduct QA")
                .fechaInicio(LocalDate.now().plusDays(2)).horaInicio(LocalTime.NOON).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.C7).tipo(type).modalidad(modality).cupoMax(capacity).precio(BigDecimal.ZERO)
                .estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("conduct@example.com").isActive(true)
                .build()).getId();
    }

    private void registerFourPlayers(long eventId) {
        Tournament event = tournaments.findById(eventId).orElseThrow();
        for (int i = 0; i < 4; i++) {
            registrations.save(TournamentRegistration.builder().tournament(event).player(player())
                    .status(RegistrationStatus.CONFIRMED).position(i + 1).build());
        }
        entityManager.flush();
        entityManager.clear();
    }

    private PlayerPadel player() {
        String suffix = UUID.randomUUID().toString();
        return players.save(PlayerPadel.builder().nombre("QA").apellido(suffix.substring(0, 6))
                .email(suffix + "@example.com").passwordHash("$2b$12$test").activo(true)
                .emailConfirmado(true).oauth2User(false).preferredLocale("es").nivelJugador(Nivel.C7).build());
    }

    private TeamState addTeam(long event) {
        var request = new TeamPlayoffAddTeamRequest();
        request.setPlayer1Id(player().getId());
        request.setPlayer2Id(player().getId());
        request.setAttended(true);
        return playoff.addTeam(event, request);
    }

    private void score(long king, int winnersScore, int losersScore) {
        KingOfCourtStateDTO state = kingOfCourt.getCurrentState(king);
        CourtDTO court = state.getCourts().get(0);
        List<Long> winners = court.getTeams().get(0).getPlayers().stream().map(player -> player.getId()).toList();
        List<Long> losers = court.getTeams().get(1).getPlayers().stream().map(player -> player.getId()).toList();
        kingOfCourt.saveMatchResult(state.getCurrentRoundId(), court.getCourtNumber(), winners, losers,
                winnersScore, losersScore, true);
    }

    private AmericanoMatchResultDto result(long match, int score) {
        return AmericanoMatchResultDto.builder().matchId(match).team1Score(score).team2Score(21 - score).build();
    }

    private long version(long event, ConductAction action) {
        return history.list(event, owner).stream().filter(item -> item.action() == action).findFirst().orElseThrow().id();
    }

    private void restore(long event, long version) {
        history.restore(event, version, history.revision(event), owner);
    }
}
