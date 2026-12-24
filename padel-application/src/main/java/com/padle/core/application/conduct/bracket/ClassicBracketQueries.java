package com.padle.core.application.conduct.bracket;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClassicBracketQueries {
    private final ClassicMatches matches;

    public List<List<ClassicMatchData>> rounds(Long tournamentId) {
        matches.findTournamentType(tournamentId)
                .orElseThrow(() -> new NoSuchElementException("Torneo no encontrado"));
        Map<Integer, List<ClassicMatchData>> byRound = matches.findByTournamentId(tournamentId).stream()
                .collect(Collectors.groupingBy(ClassicMatchData::ronda));
        int maxRound = byRound.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        return IntStream.rangeClosed(1, maxRound).mapToObj(round -> byRound.getOrDefault(round, List.of()).stream()
                        .sorted(Comparator.comparing(ClassicMatchData::partidoNumero))
                        .toList())
                .toList();
    }

    public Optional<ClassicMatchData> nextForPlayer(Long playerId) {
        return matches.findByPlayerId(playerId).stream()
                .filter(match -> match.estado() == MatchStatus.PROGRAMADO)
                .filter(match -> Objects.nonNull(match.fechaProgramada())
                        && match.fechaProgramada().isAfter(LocalDateTime.now()))
                .min(Comparator.comparing(ClassicMatchData::fechaProgramada));
    }

    public Optional<ClassicMatchData> nextRoundMatch(ClassicMatchData match) {
        return matches.findNextMatch(match);
    }
}
