package com.padle.core.application.conduct.bracket;

import com.padle.core.application.conduct.bracket.ClassicMatches.NewMatch;
import com.padle.core.application.conduct.bracket.ClassicMatches.Result;
import com.padle.core.application.conduct.bracket.ClassicMatches.Score;
import com.padle.core.application.ranking.ClassicMatchScore;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.application.tournament.TournamentType;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Команды классической сетки поверх типизированного порта хранения. */
public class ClassicBracketCommands {

    private final ClassicMatches matches;
    private final RankingService rankings;

    public ClassicBracketCommands(ClassicMatches matches, RankingService rankings) {
        this.matches = matches;
        this.rankings = rankings;
    }

    @Transactional
    public void generateInitialBracket(Long tournamentId, List<Long> playerIds) {
        TournamentType tournamentType = matches.findTournamentType(tournamentId)
                .orElseThrow(() -> new NoSuchElementException("Torneo no encontrado"));
        MatchType matchType = tournamentType == TournamentType.KING_OF_COURT
                ? MatchType.INDIVIDUAL
                : MatchType.PAREJAS;
        List<NewMatch> initialMatches = Stream.iterate(new Round(1, playerIds.size() / 2),
                        round -> round.matchCount() > 0, round -> new Round(round.number() + 1, round.matchCount() / 2))
                .flatMap(round -> generateRound(tournamentId, playerIds, matchType, round))
                .toList();

        matches.create(initialMatches);
    }

    @Transactional
    public ClassicMatchData recordResult(Long tournamentId, Long matchId, Score score) {
        ClassicMatchData match = requireMatch(tournamentId, matchId);
        Result result = calculateResult(match, score, LocalDateTime.now());
        ClassicMatchData updatedMatch = matches.saveResult(matchId, result);
        recordRankings(updatedMatch);
        return updatedMatch;
    }

    @Transactional
    public void advanceWinner(Long tournamentId, Long matchId, Long winnerId) {
        ClassicMatchData current = requireMatch(tournamentId, matchId);
        matches.findNextMatch(current).ifPresent(next -> putWinnerInFirstFreeSlot(next, winnerId));
    }

    private ClassicMatchData requireMatch(Long tournamentId, Long matchId) {
        return matches.findById(matchId)
                .filter(match -> Objects.equals(match.tournamentId(), tournamentId))
                .orElseThrow(() -> new NoSuchElementException("Partido no encontrado con ID: " + matchId));
    }

    private static Stream<NewMatch> generateRound(Long tournamentId, List<Long> playerIds, MatchType type, Round round) {
        return IntStream.range(0, round.matchCount()).mapToObj(index -> new NewMatch(
                tournamentId, round.number(), index + 1, type,
                round.number() == 1 ? playerIds.get(index * 2) : null,
                round.number() == 1 ? playerIds.get(index * 2 + 1) : null));
    }

    private void putWinnerInFirstFreeSlot(ClassicMatchData match, Long winnerId) {
        if (match.player1Id() == null) {
            matches.updatePlayers(match.id(), winnerId, match.player2Id());
        } else if (match.player2Id() == null) {
            matches.updatePlayers(match.id(), match.player1Id(), winnerId);
        }
    }

    private static Result calculateResult(ClassicMatchData match, Score score, LocalDateTime finishedAt) {
        int setsDifference = setOutcome(score.set1Equipo1(), score.set1Equipo2())
                + setOutcome(score.set2Equipo1(), score.set2Equipo2())
                + setOutcome(score.set3Equipo1(), score.set3Equipo2())
                + setOutcome(score.superSetEquipo1(), score.superSetEquipo2());
        Long winner = match.ganadorId();
        Long loser = match.perdedorId();
        if (setsDifference > 0) {
            winner = match.player1Id();
            loser = match.player2Id();
        } else if (setsDifference < 0) {
            winner = match.player2Id();
            loser = match.player1Id();
        }
        int firstTotal = total(score.set1Equipo1(), score.set2Equipo1(), score.set3Equipo1(), score.superSetEquipo1());
        int secondTotal = total(score.set1Equipo2(), score.set2Equipo2(), score.set3Equipo2(), score.superSetEquipo2());
        return new Result(score, winner, loser, firstTotal, secondTotal, finishedAt);
    }

    private static int setOutcome(Integer first, Integer second) {
        if (first == null || second == null) {
            return 0;
        }
        // Равный счёт полного сета учитывается в пользу второй стороны.
        return first > second ? 1 : -1;
    }

    private static int total(Integer... points) {
        return Stream.of(points).filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
    }

    private void recordRankings(ClassicMatchData match) {
        if (match.ganadorId() == null) {
            return;
        }
        var score = new ClassicMatchScore(match.ronda(), match.set1Equipo1(), match.set1Equipo2(),
                match.set2Equipo1(), match.set2Equipo2(), match.set3Equipo1(), match.set3Equipo2());
        rankings.registrarVictoria(match.ganadorId(), score);
        Optional.ofNullable(match.perdedorId()).ifPresent(loser -> rankings.registrarDerrota(loser, score));
    }

    private record Round(int number, int matchCount) {
    }
}
