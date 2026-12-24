package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtCommands;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Court;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Event;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Player;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Round;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Team;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapperImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверяет {@link KingOfCourtService#nextRound(Long)} на графе проведения (без
 * Spring-контекста и БД, порт хранения заменён Mockito-моком) — что история партнёрств, построенная
 * из фактически сыгранного раунда ({@code KingOfCourtPairingEngine}), действительно долетает до
 * выбора команд следующего раунда и позволяет избежать повтора, когда это возможно.
 */
@ExtendWith(MockitoExtension.class)
class KingOfCourtServiceNextRoundTest {

    @Mock private KingOfCourtConduct conduct;
    @Mock private WebSocketService webSocketService;
    @Mock private TournamentAccessService tournamentAccessService;
    @Mock private AdditionalPoints additionalPoints;

    private KingOfCourtService kingOfCourtService;

    private Player a, b, c, d, e, f, g, h;
    private Run king;
    private Round round1;
    private List<Round> persistedRounds;

    @BeforeEach
    void setUp() {
        var mapper = new KingOfCourtMapperImpl();
        var stateReader = new KingOfCourtStateReader(conduct, mapper, additionalPoints);
        var notifications = new KingOfCourtWebSocketNotifications(stateReader, mapper, webSocketService);
        kingOfCourtService = new KingOfCourtService(
                new KingOfCourtCommands(conduct, notifications), stateReader, tournamentAccessService);

        a = player(1L);
        b = player(2L);
        c = player(3L);
        d = player(4L);
        e = player(5L);
        f = player(6L);
        g = player(7L);
        h = player(8L);

        king = new Run();
        king.setId(100L);
        king.setTournament(new Event(1L, "", false, false, null, null, null));
        king.setMaxCourts(2);
        king.setCalibrationRounds(0);
        king.setCurrentRound(1);
        king.setIsActive(true);
        king.setIsFinished(false);
        round1 = round1();
        round1.setTournamentKing(king);
        persistedRounds = new ArrayList<>(List.of(round1));

        when(conduct.run(100L)).thenReturn(Optional.of(king));
        when(conduct.rounds(king)).thenAnswer(invocation -> List.copyOf(persistedRounds));
        doAnswer(invocation -> {
            Round savedRound = invocation.getArgument(0);
            savedRound.setId(11L);
            persistedRounds.add(savedRound);
            return null;
        }).when(conduct).saveRound(any(Round.class));
        doAnswer(invocation -> {
            Court court = invocation.getArgument(0);
            court.getRound().getCourts().add(court);
            return null;
        }).when(conduct).createCourt(any(Court.class));
        when(conduct.allResultsEntered(round1.getId())).thenReturn(true);
        when(conduct.playerCount(100L)).thenReturn(8);
        when(conduct.ranking(100L)).thenReturn(List.of());
    }

    @Test
    void nextRound_whenJustWinningPairsMeetAgain_avoidsRepeatingTheirLastPartnership() {
        ArgumentCaptor<Court> savedCourts = ArgumentCaptor.forClass(Court.class);

        kingOfCourtService.nextRound(100L);

        verify(conduct, times(2)).createCourt(savedCourts.capture());
        List<Court> createdCourts = savedCourts.getAllValues();
        assertThat(createdCourts).hasSize(2);

        Court topCourt = createdCourts.stream()
                .filter(court -> playersOf(court).equals(Set.of(a.id(), b.id(), e.id(), f.id())))
                .findFirst().orElseThrow();
        assertTeamsAvoidRepeat(topCourt, a, b, e, f);

        Court bottomCourt = createdCourts.stream()
                .filter(court -> playersOf(court).equals(Set.of(c.id(), d.id(), g.id(), h.id())))
                .findFirst().orElseThrow();
        assertTeamsAvoidRepeat(bottomCourt, c, d, g, h);
    }

    private void assertTeamsAvoidRepeat(Court court, Player... playersWhoJustPaired) {
        assertThat(court.getTeams()).hasSize(2);
        Set<Set<Long>> newPairs = court.getTeams().stream()
                .map(team -> Set.of(team.player1().id(), team.player2().id()))
                .collect(Collectors.toSet());

        // Четверка состоит из двух пар, которые только что выиграли свои матчи вместе —
        // новое разбиение не должно быть точно тем же самым.
        Set<Long> firstPreviousPair = Set.of(playersWhoJustPaired[0].id(), playersWhoJustPaired[1].id());
        Set<Long> secondPreviousPair = Set.of(playersWhoJustPaired[2].id(), playersWhoJustPaired[3].id());
        assertThat(newPairs).isNotEqualTo(Set.of(firstPreviousPair, secondPreviousPair));

        Set<Long> coveredPlayers = newPairs.stream().flatMap(Set::stream).collect(Collectors.toSet());
        assertThat(coveredPlayers).containsExactlyInAnyOrder(
                playersWhoJustPaired[0].id(), playersWhoJustPaired[1].id(),
                playersWhoJustPaired[2].id(), playersWhoJustPaired[3].id());
    }

    private static Set<Long> playersOf(Court court) {
        return court.getPlayers().stream().map(Player::id).collect(Collectors.toSet());
    }

    private Round round1() {
        Round round = new Round();
        round.setId(10L);
        round.setRoundNumber(1);
        round.setIsCompleted(true);

        Court court1 = courtWithResult(1001L, 1, List.of(a, b, c, d), a, b, c, d);
        Court court2 = courtWithResult(1002L, 2, List.of(e, f, g, h), e, f, g, h);
        court1.setRound(round);
        court2.setRound(round);
        court1.getResult().setCourt(court1);
        court2.getResult().setCourt(court2);
        round.setCourts(List.of(court1, court2));
        return round;
    }

    private Court courtWithResult(Long courtId, int courtNumber, List<Player> players,
            Player winner1, Player winner2, Player loser1, Player loser2) {
        Court court = new Court();
        court.setId(courtId);
        court.setCourtNumber(courtNumber);
        court.setPlayers(new ArrayList<>(players));

        court.setTeams(List.of(new Team(1, winner1, winner2), new Team(2, loser1, loser2)));

        Result result = new Result();
        result.setWinner1(winner1);
        result.setWinner2(winner2);
        result.setLoser1(loser1);
        result.setLoser2(loser2);
        result.setWinnersScore(21);
        result.setLosersScore(15);
        court.setResult(result);

        return court;
    }

    private static Player player(Long id) {
        return new Player(id, "Jugador " + id, null, null);
    }
}
