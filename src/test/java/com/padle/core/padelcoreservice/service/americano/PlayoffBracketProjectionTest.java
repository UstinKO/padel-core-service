package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.*;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;

class PlayoffBracketProjectionTest {
    @Test void fullSixteenFollowsActualWinnersThroughReorderedQuarterFinalsToFinal() {
        var nodes = graph(16);
        var links = PlayoffBracketProjection.transitions(nodes, List.of(), List.of());
        assertThat(links).hasSize(14);
        assertThat(links).contains(new Transition(1L, 102L, 1, State.CONFIRMED));
        assertThat(links).contains(new Transition(102L, 202L, 2, State.CONFIRMED));
        assertThat(links).contains(new Transition(202L, 300L, 2, State.CONFIRMED));
        assertThat(links).allSatisfy(link -> assertThat(link.state()).isEqualTo(State.CONFIRMED));
        assertThat(PlayoffBracketProjection.direct(nodes, List.of(), ranking(16), true)).isEmpty();
    }

    @Test void twelveHasFourRealDirectSlotsAndNoFictitiousRoundOfSixteen() {
        var nodes = graph(12);
        assertThat(PlayoffBracketProjection.transitions(nodes, List.of(), List.of())).hasSize(10);
        assertThat(PlayoffBracketProjection.direct(nodes, List.of(), ranking(12), true)).hasSize(4)
                .allSatisfy(direct -> assertThat(direct.state()).isEqualTo(State.CONFIRMED));
        assertThat(nodes).filteredOn(node -> node.stage().equals("ROUND_OF_16")).hasSize(4);
        assertThat(PlayoffBracketProjection.direct(nodes, List.of(), ranking(12), false)).isEmpty();
    }

    @Test void unknownAndAmbiguousHistoryNeverInventsTransitions() {
        var nodes = new ArrayList<>(graph(16));
        nodes.add(match(999, "ROUND_OF_16", 1, 99));
        assertThat(PlayoffBracketProjection.transitions(nodes, List.of(), List.of()))
                .noneMatch(link -> link.sourceMatchId().equals(1L) || link.sourceMatchId().equals(999L));
        assertThat(PlayoffBracketProjection.transitions(List.of(match(1, "ROUND_OF_16", 1, 2),
                match(2, "FINAL", 1, 3)), List.of(), List.of())).isEmpty();
    }

    @Test void confirmedSlotTakesPrecedenceOverProvisionalAndCourtDoesNotDefineIdentity() {
        var nodes = graph(16);
        var confirmed = new Transition(1L, 102L, 1, State.CONFIRMED);
        var provisional = new Transition(1L, 103L, 2, State.PRELIMINARY);
        assertThat(PlayoffBracketProjection.transitions(nodes, List.of(confirmed), List.of(provisional)))
                .contains(confirmed).doesNotContain(provisional);
        var changedCourt = nodes.stream().map(n -> new Source(n.matchId(), n.number(), n.stage(), n.status(), 5,
                n.first(), n.second(), n.completed(), n.winnerTeamId(), n.firstGames(), n.secondGames())).toList();
        assertThat(PlayoffBracketProjection.transitions(changedCourt, List.of(), List.of()))
                .containsExactlyElementsOf(PlayoffBracketProjection.transitions(nodes, List.of(), List.of()));
    }

    private List<Source> graph(int size) {
        var nodes = new ArrayList<Source>();
        int incoming = size == 16 ? 8 : 4;
        for (int i = 0; i < incoming; i++) nodes.add(match(i + 1, "ROUND_OF_16", i + 1 + (size == 12 ? 4 : 0), 30 + i));
        int[][] pairs = size == 16 ? new int[][] {{3, 7}, {1, 5}, {4, 8}, {2, 6}}
                : new int[][] {{1, 5}, {2, 6}, {3, 7}, {4, 8}};
        for (int i = 0; i < 4; i++) nodes.add(match(101 + i, "QUARTER_FINAL", pairs[i][0], pairs[i][1]));
        nodes.add(match(201, "SEMI_FINAL", pairs[2][0], pairs[0][0]));
        nodes.add(match(202, "SEMI_FINAL", pairs[3][0], pairs[1][0]));
        nodes.add(match(300, "FINAL", pairs[2][0], pairs[3][0]));
        return nodes;
    }

    private List<Team> ranking(int size) { return IntStream.rangeClosed(1, size).mapToObj(this::team).toList(); }
    private Team team(int id) { return new Team((long) id, id, "Pair " + id); }
    private Source match(long id, String stage, int first, int second) {
        return new Source(id, (int) id, stage, "COMPLETED", null, team(first), team(second), true, (long) first, 6, 4);
    }
}
