package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.TeamPlayoffQuarterFinals;
import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.persistence.conduct.americano.JpaTeamPlayoffWrites;
import com.padle.core.persistence.conduct.americano.TeamPlayoffWriteMapper;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import com.padle.core.padelcoreservice.mapper.TeamPlayoffRoundMapper;
import com.padle.core.persistence.conduct.americano.JpaTeamPlayoffReads;
import com.padle.core.persistence.conduct.americano.TeamPlayoffReadMapper;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PlayoffOpponentMapper;
import com.padle.core.padelcoreservice.mapper.TeamPlayingSideMapper;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.persistence.conduct.americano.*;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.mapstruct.factory.Mappers;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Реальный сервис и движок посева; репозитории сохраняют только синтетическое состояние. */
class TeamPlayoffSevenTeamsTest {
    private final TournamentRepository tournaments = mock(TournamentRepository.class);
    private final AmericanoTeamRepository teams = mock(AmericanoTeamRepository.class);
    private final AmericanoRoundRepository rounds = mock(AmericanoRoundRepository.class);
    private final AmericanoMatchRepository matches = mock(AmericanoMatchRepository.class);
    private final PlayoffMatchingEngine engine = new PlayoffMatchingEngine();
    private final TeamPlayoffReadMapper readMapper = Mappers.getMapper(TeamPlayoffReadMapper.class);
    private final JpaTeamPlayoffReads reads = new JpaTeamPlayoffReads(teams, rounds,
            matches, readMapper);
    private final TournamentCardStore cards = mock(TournamentCardStore.class);
    private final TeamPlayoffReadService readService = new TeamPlayoffReadService(reads,
            Mappers.getMapper(TeamPlayingSideMapper.class), Mappers.getMapper(TeamPlayoffRoundMapper.class), cards);
    private final JpaTeamPlayoffWrites writes = new JpaTeamPlayoffWrites(
            tournaments, mock(PlayerRepository.class), mock(TournamentRegistrationRepository.class), teams, rounds, matches,
            Mappers.getMapper(TeamPlayoffWriteMapper.class), readMapper);
    private final TeamPlayoffService service = PlayoffServiceFixture.create(
            readService, writes, new TeamPlayoffMatchCommands(writes), mock(TeamPlayoffParticipants.class), mock(TournamentRegistrations.class),
            mock(WebSocketService.class), engine, mock(SoloRosterTeams.class),
            mock(TeamQualificationScheduling.class), mock(TeamPlayoffQuarterFinals.class), reads);
    private final TeamPlayoffOpponentSources sources = new TeamPlayoffOpponentSources(reads,
            Mappers.getMapper(PlayoffOpponentMapper.class), engine);
    private final Tournament event = Tournament.builder().id(1L).tipo(TournamentType.AMERICANO_TEAMS)
            .estado(TournamentStatus.REGISTRO_ABIERTO).fechaInicio(LocalDate.of(2026, 12, 19)).horaInicio(LocalTime.NOON).build();
    private final List<AmericanoRound> savedRounds = new ArrayList<>();
    private final List<AmericanoMatch> savedMatches = new ArrayList<>();
    private List<AmericanoTeam> ranking;

    @BeforeEach
    void setup() {
        ranking = IntStream.rangeClosed(1, 7).mapToObj(number -> AmericanoTeam.builder().id((long) number)
                .tournament(event).teamNumber(10 + number).status(AmericanoPlayerStatus.ACTIVE)
                .attended(true).player2Name("Guest " + number)
                .matchesPlayed(2).matchesWon(number <= 2 ? 2 : number <= 5 ? 1 : 0).build()).toList();
        savedRounds.add(AmericanoRound.builder().id(1L).tournament(event).phase(TournamentPhase.QUALIFICATION)
                .roundNumber(1).status(AmericanoRoundStatus.COMPLETED).courts(3).build());
        when(tournaments.findById(1L)).thenReturn(Optional.of(event));
        when(teams.findPlayoffRankingByTournamentId(1L)).thenReturn(ranking);
        when(teams.findById(anyLong())).thenAnswer(call -> ranking.stream()
                .filter(team -> team.getId().equals(call.getArgument(0))).findFirst());
        when(rounds.findMaxRoundNumber(1L)).thenReturn(Optional.of(1));
        when(rounds.findByTournamentIdAndPhase(eq(1L), any())).thenAnswer(call -> savedRounds.stream()
                .filter(round -> round.getPhase() == call.getArgument(1)).toList());
        when(rounds.findById(anyLong())).thenAnswer(call -> savedRounds.stream()
                .filter(round -> round.getId().equals(call.getArgument(0))).findFirst());
        when(rounds.save(any())).thenAnswer(call -> {
            AmericanoRound round = call.getArgument(0);
            if (round.getId() == null) {
                round.setId((long) savedRounds.size() + 1);
                savedRounds.add(round);
            }
            return round;
        });
        when(matches.findById(anyLong())).thenAnswer(call -> savedMatches.stream()
                .filter(match -> match.getId().equals(call.getArgument(0))).findFirst());
        when(matches.findByTournamentIdAndPlayoffStage(eq(1L), any())).thenAnswer(call ->
                stage(call.getArgument(1)));
        when(matches.findByTournamentIdAndPhase(eq(1L), any())).thenAnswer(call -> savedMatches.stream()
                .filter(match -> match.getRound().getPhase() == call.getArgument(1)).toList());
        when(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(1L)).thenAnswer(call -> List.copyOf(savedMatches));
        when(matches.save(any())).thenAnswer(call -> save(call.getArgument(0)));
        when(matches.saveAll(any())).thenAnswer(call -> {
            Iterable<AmericanoMatch> incoming = call.getArgument(0);
            incoming.forEach(this::save);
            return incoming;
        });
        when(matches.countByRoundId(anyLong())).thenAnswer(call -> savedMatches.stream()
                .filter(match -> match.getRound().getId().equals(call.getArgument(0))).count());
        when(matches.countCompletedMatchesInRound(anyLong())).thenAnswer(call -> (int) savedMatches.stream()
                .filter(match -> match.getRound().getId().equals(call.getArgument(0)) && match.isCompleted()).count());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7})
    void allQuarterfinalOutcomesKeepSevenTeamsAndFinishWithoutAFakeByeResult(int outcomes) {
        service.initPlayoff(1L);
        assertThat(stage(PlayoffStage.QUARTER_FINAL)).hasSize(3);
        assertThat(stage(PlayoffStage.SEMI_FINAL)).hasSize(2);
        assertThat(stage(PlayoffStage.FINAL)).hasSize(1);
        assertThat(savedMatches.stream().flatMap(match -> Stream.of(match.getTeam1Id(), match.getTeam2Id()))
                .filter(java.util.Objects::nonNull)).containsExactlyInAnyOrderElementsOf(ranking.stream().map(AmericanoTeam::getId).toList());
        var semifinal = stage(PlayoffStage.SEMI_FINAL).get(0);
        assertThat(semifinal.getTeam1Id()).isEqualTo(1L);
        assertThat(semifinal.getCourtNumber()).isNull();
        assertThat(semifinal.getTeam1Games()).isNull();
        assertThat(semifinal.getStatus()).isEqualTo(AmericanoRoundStatus.PENDING);
        assertThat(sources.read(1).direct()).singleElement().satisfies(direct -> {
            assertThat(direct.team().id()).isEqualTo(1L);
            assertThat(direct.destinationMatchId()).isEqualTo(semifinal.getId());
        });
        assertThatThrownBy(() -> service.initPlayoff(1L)).isInstanceOf(InvalidStateException.class);
        assertThat(savedMatches).hasSize(6);
        var expected = new ArrayList<Long>();
        expected.add(1L);
        var quarters = stage(PlayoffStage.QUARTER_FINAL);
        for (int offset = 0; offset < 3; offset++) {
            int index = (offset + outcomes) % 3;
            var quarter = quarters.get(index);
            boolean firstWins = (outcomes & (1 << index)) == 0;
            expected.add(firstWins ? quarter.getTeam1Id() : quarter.getTeam2Id());
            service.submitPlayoffResult(quarter.getId(), firstWins ? 6 : 2, firstWins ? 2 : 6);
            if (offset < 2) assertThat(stage(PlayoffStage.SEMI_FINAL)).noneMatch(AmericanoMatch::isInProgress);
        }
        assertThat(stage(PlayoffStage.SEMI_FINAL).stream()
                .flatMap(match -> Stream.of(match.getTeam1Id(), match.getTeam2Id())))
                .containsExactlyInAnyOrderElementsOf(expected);
        assertThat(sources.read(1).direct()).singleElement().satisfies(direct -> assertThat(direct.team().id()).isEqualTo(1L));
        assertThat(stage(PlayoffStage.SEMI_FINAL)).allSatisfy(match -> {
            assertThat(match.isQueued()).isTrue();
            assertThat(match.getCourtNumber()).isNull();
            assertThat(match.getStartedAt()).isNull();
        });
        for (var match : stage(PlayoffStage.SEMI_FINAL)) {
            service.assignCourtToQueuedMatch(match.getId(), 1);
            assertThat(match.getStartedAt()).isNotNull();
            service.submitPlayoffResult(match.getId(), 6, 2);
        }
        service.submitPlayoffResult(stage(PlayoffStage.FINAL).get(0).getId(), 2, 6);
        assertThat(event.getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
        assertThat(savedMatches).hasSize(6).allMatch(AmericanoMatch::isCompleted);
        assertThat(ranking).allSatisfy(team -> assertThat(team.getMatchesPlayed()).isEqualTo(2));
        assertThat(ranking).filteredOn(team -> Integer.valueOf(1).equals(team.getCurrentPosition())).hasSize(1);
        assertThat(ranking).filteredOn(team -> Integer.valueOf(2).equals(team.getCurrentPosition())).hasSize(1);
        assertThatThrownBy(() -> service.regeneratePlayoff(1L)).isInstanceOf(InvalidStateException.class);
    }

    @Test
    void directSlotCannotBeConfirmedWithoutAnOpponent() {
        service.initPlayoff(1L);
        assertThatThrownBy(() -> service.confirmPlayoffPair(stage(PlayoffStage.SEMI_FINAL).get(0).getId(), false, null))
                .isInstanceOf(InvalidStateException.class);
    }

    @Test
    void absentEighthTeamDoesNotHideTheDirectPassOfSevenActiveTeams() {
        var absent = AmericanoTeam.builder().id(8L).tournament(event).teamNumber(18)
                .status(AmericanoPlayerStatus.NO_SHOW).matchesPlayed(0).matchesWon(0).build();
        when(teams.findPlayoffRankingByTournamentId(1L))
                .thenReturn(Stream.concat(ranking.stream(), Stream.of(absent)).toList());
        service.initPlayoff(1L);
        assertThat(sources.read(1).direct()).singleElement()
                .satisfies(direct -> assertThat(direct.team().id()).isEqualTo(1L));
        assertThat(savedMatches).noneMatch(match -> Long.valueOf(8).equals(match.getTeam1Id())
                || Long.valueOf(8).equals(match.getTeam2Id()));
    }

    @Test
    void directPassDoesNotPreventCorrectionBeforeQuarterfinalWinnersAreSeeded() {
        service.initPlayoff(1L);
        var quarter = stage(PlayoffStage.QUARTER_FINAL).get(0);
        service.submitPlayoffResult(quarter.getId(), 6, 2);
        service.submitPlayoffResult(quarter.getId(), 2, 6);
        for (var remaining : stage(PlayoffStage.QUARTER_FINAL).subList(1, 3)) {
            service.submitPlayoffResult(remaining.getId(), 6, 2);
        }
        assertThat(stage(PlayoffStage.SEMI_FINAL).stream()
                .flatMap(match -> Stream.of(match.getTeam1Id(), match.getTeam2Id())))
                .contains(1L, quarter.getTeam2Id()).doesNotContain(quarter.getTeam1Id());
        assertThatThrownBy(() -> service.submitPlayoffResult(quarter.getId(), 6, 2))
                .isInstanceOf(InvalidStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"2,1", "3,1", "4,3", "5,3", "6,3", "8,7", "9,8", "15,14", "16,15"})
    void otherSizesKeepTheirExistingNumberOfMatches(int count, int expectedMatches) {
        var participants = IntStream.rangeClosed(1, count).mapToObj(number -> AmericanoTeam.builder()
                .id((long) number).tournament(event).status(AmericanoPlayerStatus.ACTIVE)
                .teamNumber(number).matchesPlayed(2).matchesWon(number <= count / 2 ? 2 : 0).build()).toList();
        when(teams.findPlayoffRankingByTournamentId(1L)).thenReturn(participants);
        when(teams.findById(anyLong())).thenAnswer(call -> participants.stream()
                .filter(team -> team.getId().equals(call.getArgument(0))).findFirst());
        service.initPlayoff(1L);
        assertThat(savedMatches).hasSize(expectedMatches);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoredEarlierStageDoesNotOverrideLaterElimination(boolean reverse) {
        ranking.get(0).setCurrentPosition(1);
        ranking.get(4).setCurrentPosition(2);
        var card = TournamentStorageMapper.INSTANCE.snapshot(event);
        when(cards.find(event.getId())).thenReturn(Optional.of(card));
        var semifinalRound = AmericanoRound.builder().id(10L).tournament(event).phase(TournamentPhase.PLAYOFF)
                .roundNumber(3).status(AmericanoRoundStatus.COMPLETED).build();
        var quarterRound = AmericanoRound.builder().id(20L).tournament(event).phase(TournamentPhase.PLAYOFF)
                .roundNumber(2).status(AmericanoRoundStatus.COMPLETED).build();
        var semifinal = AmericanoMatch.builder().id(10L).tournament(event).round(semifinalRound).matchNumber(1)
                .playoffStage(PlayoffStage.SEMI_FINAL).status(AmericanoRoundStatus.COMPLETED)
                .team1Id(1L).team2Id(3L).team1Games(6).team2Games(2).build();
        var quarter = AmericanoMatch.builder().id(20L).tournament(event).round(quarterRound).matchNumber(1)
                .playoffStage(PlayoffStage.QUARTER_FINAL).status(AmericanoRoundStatus.COMPLETED)
                .team1Id(3L).team2Id(4L).team1Games(6).team2Games(4).build();
        savedMatches.addAll(reverse ? List.of(quarter, semifinal) : List.of(semifinal, quarter));

        var result = service.getQualRanking(1L).getRanking();

        assertThat(result).filteredOn(row -> row.getId().equals(3L)).singleElement().satisfies(row -> {
            assertThat(row.getTournamentStatus()).isEqualTo("ELIMINATED");
            assertThat(row.getEliminatedStage()).isEqualTo("SEMI_FINAL");
        });
        assertThat(result).filteredOn(row -> row.getId().equals(4L)).singleElement().satisfies(row -> {
            assertThat(row.getTournamentStatus()).isEqualTo("ELIMINATED");
            assertThat(row.getEliminatedStage()).isEqualTo("QUARTER_FINAL");
        });
        assertThat(result).filteredOn(row -> row.getId().equals(1L)).singleElement()
                .satisfies(row -> assertThat(row.getTournamentStatus()).isEqualTo("CHAMPION"));
        assertThat(result).filteredOn(row -> row.getId().equals(5L)).singleElement()
                .satisfies(row -> assertThat(row.getTournamentStatus()).isEqualTo("RUNNER_UP"));
    }

    private List<AmericanoMatch> stage(PlayoffStage stage) {
        return savedMatches.stream().filter(match -> match.getPlayoffStage() == stage).toList();
    }

    private AmericanoMatch save(AmericanoMatch match) {
        if (match.getId() == null) {
            match.setId((long) savedMatches.size() + 1);
            savedMatches.add(match);
        }
        return match;
    }
}
