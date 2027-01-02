package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.web.live.PlayoffOpponentSources;
import com.padle.core.padelcoreservice.mapper.PlayoffOpponentMapper;
import com.padle.core.persistence.conduct.americano.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TeamPlayoffOpponentSourcesTest {
    private final AmericanoMatchRepository matches = mock(AmericanoMatchRepository.class);
    private final AmericanoTeamRepository teams = mock(AmericanoTeamRepository.class);
    private final TeamPlayoffOpponentSources service = new TeamPlayoffOpponentSources(
            new JpaTeamPlayoffReads(teams, mock(AmericanoRoundRepository.class), matches, Mappers.getMapper(TeamPlayoffReadMapper.class)),
            Mappers.getMapper(PlayoffOpponentMapper.class), new PlayoffMatchingEngine());
    private List<AmericanoTeam> ranked;
    private List<AmericanoMatch> fixtures;

    @BeforeEach void setup() {
        ranked = IntStream.rangeClosed(1, 12).mapToObj(number -> AmericanoTeam.builder()
                .id((long) number).teamNumber(number).status(AmericanoPlayerStatus.ACTIVE)
                .matchesPlayed(2).matchesWon(number <= 4 ? 2 : number <= 8 ? 1 : 0).build()).toList();
        fixtures = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            fixtures.add(match(200 + i, i + 1, PlayoffStage.ROUND_OF_16, (long) (5 + i), (long) (12 - i)));
            fixtures.add(match(500 + i, i + 1, PlayoffStage.QUARTER_FINAL, null, null));
        }
        when(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(1L)).thenReturn(fixtures);
        when(teams.findPlayoffRankingByTournamentId(1L)).thenReturn(ranked);
    }

    @Test void twelveTeamsHaveFourReadOnlyPreviewsAndNoPersistedAssignments() {
        var result = service.read(1);
        assertThat(result.waiting()).hasSize(4).allSatisfy(wait -> {
            assertThat(wait.state()).isEqualTo(PlayoffOpponentSources.State.PRELIMINARY);
            assertThat(wait.source().stage()).isEqualTo("ROUND_OF_16");
            assertThat(wait.source().court()).isNull();
            assertThat(wait.destinationCourt()).isNull();
            assertThat(wait.destinationSlot()).isEqualTo(2);
        });
        assertThat(result.transitions()).hasSize(4);
        assertThat(result.waiting()).extracting(w -> w.source().matchId()).doesNotHaveDuplicates();
        assertThat(fixtures).filteredOn(m -> m.getPlayoffStage() == PlayoffStage.QUARTER_FINAL)
                .allSatisfy(m -> { assertThat(m.getTeam1Id()).isNull(); assertThat(m.getTeam2Id()).isNull(); });
        assertThat(fixtures).allSatisfy(m -> assertThat(m.getNextMatchId()).isNull());
        verify(matches).findByTournamentIdOrderByRoundIdAscMatchNumberAsc(1L);
        verify(teams).findPlayoffRankingByTournamentId(1L);
        verifyNoMoreInteractions(matches, teams);
    }

    @Test void courtChangeAndReuseNeverChangeTheSourceIdentity() {
        var original = service.read(1).waiting().get(0);
        var source = find(original.source().matchId());
        source.setCourtNumber(3);
        source.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        assertThat(waiting(original.team().id()).source().court()).isEqualTo(3);
        source.setCourtNumber(5);
        fixtures.add(match(999, 99, PlayoffStage.SEMI_FINAL, 10L, 11L));
        find(999).setCourtNumber(3);
        var updated = waiting(original.team().id());
        assertThat(updated.source().matchId()).isEqualTo(original.source().matchId());
        assertThat(updated.source().court()).isEqualTo(5);
        assertThat(updated.destinationCourt()).isNull();
        assertThat(updated.source().status()).isEqualTo("IN_PROGRESS");
    }

    @Test void persistedPartialSlotIsConfirmedAndWinnerAssignmentRemovesWaiting() {
        var source = find(200);
        source.setNextMatchId(500L);
        source.setNextMatchSlot(2);
        var destination = find(500);
        destination.setTeam1Id(1L);
        var confirmed = waiting(1);
        assertThat(confirmed.state()).isEqualTo(PlayoffOpponentSources.State.CONFIRMED);
        assertThat(confirmed.source().matchId()).isEqualTo(200L);
        assertThat(confirmed.destinationMatchId()).isEqualTo(500L);
        source.setTeam1Games(6);
        source.setTeam2Games(2);
        source.setStatus(AmericanoRoundStatus.COMPLETED);
        destination.setTeam2Id(5L);
        assertThat(service.read(1).waiting()).noneMatch(w -> w.team().id().equals(1L));
        assertThat(service.read(1).transitions()).contains(new PlayoffOpponentSources.Transition(200L, 500L, 2,
                PlayoffOpponentSources.State.CONFIRMED));
    }

    @Test void qualificationIsExplainedWithoutDeclaringProvisionalByesQualified() {
        ranked.get(0).setMatchesPlayed(1);
        var result = service.read(1);
        assertThat(result.waiting()).isEmpty();
        assertThat(result.reason()).isEqualTo(PlayoffOpponentSources.Reason.QUALIFICATION);
    }

    @Test void unknownSourceIsNotFilledWithAnArbitraryMatch() {
        find(200).setTeam2Id(null);
        find(201).setTeam2Id(null);
        find(202).setTeam2Id(null);
        find(203).setTeam2Id(null);
        var result = service.read(1);
        assertThat(result.waiting()).hasSize(4).allSatisfy(wait -> {
            assertThat(wait.state()).isEqualTo(PlayoffOpponentSources.State.UNKNOWN);
            assertThat(wait.source()).isNull();
        });
        assertThat(result.transitions()).isEmpty();
    }

    @Test void resultCorrectionChangesTheReadModelWithoutRewritingTheBracket() {
        var initial = service.read(1);
        var source = find(initial.waiting().get(0).source().matchId());
        source.setTeam1Games(6);
        source.setTeam2Games(2);
        source.setStatus(AmericanoRoundStatus.COMPLETED);
        var firstWinner = service.read(1);
        source.setTeam1Games(2);
        source.setTeam2Games(6);
        var corrected = service.read(1);
        assertThat(firstWinner.waiting()).isNotEmpty();
        assertThat(corrected.waiting()).isNotEmpty();
        assertThat(firstWinner.waiting().stream().map(PlayoffOpponentSources.Waiting::source)
                .filter(s -> s != null && s.matchId().equals(source.getId())).findFirst().orElseThrow().winnerTeamId())
                .isEqualTo(source.getTeam1Id());
        assertThat(corrected.waiting().stream().map(PlayoffOpponentSources.Waiting::source)
                .filter(s -> s != null && s.matchId().equals(source.getId())).findFirst().orElseThrow().winnerTeamId())
                .isEqualTo(source.getTeam2Id());
        assertThat(fixtures).filteredOn(m -> m.getPlayoffStage() == PlayoffStage.QUARTER_FINAL)
                .allSatisfy(m -> { assertThat(m.getTeam1Id()).isNull(); assertThat(m.getTeam2Id()).isNull(); });
        assertThat(service.read(1)).isEqualTo(corrected);
    }

    private PlayoffOpponentSources.Waiting waiting(long teamId) {
        return service.read(1).waiting().stream().filter(w -> w.team().id() == teamId).findFirst().orElseThrow();
    }

    private AmericanoMatch find(long id) {
        return fixtures.stream().filter(m -> m.getId() == id).findFirst().orElseThrow();
    }

    private static AmericanoMatch match(long id, int number, PlayoffStage stage, Long first, Long second) {
        return AmericanoMatch.builder().id(id).matchNumber(number).playoffStage(stage)
                .team1Id(first).team2Id(second).status(AmericanoRoundStatus.PENDING).build();
    }
}
