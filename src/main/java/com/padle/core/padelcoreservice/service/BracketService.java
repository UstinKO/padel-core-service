package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches;
import com.padle.core.application.conduct.bracket.ClassicMatches.NewMatch;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.conduct.bracket.MatchType;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.BracketMatchDto;
import com.padle.core.padelcoreservice.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class BracketService {

    private final ClassicMatches matches;
    private final MatchMapper matchMapper;
    private final PlayerProfiles playerProfiles;

    public List<List<BracketMatchDto>> getTournamentBracket(Long tournamentId) {
        requireTournamentType(tournamentId);
        Map<Integer, List<ClassicMatchData>> byRound = matches.findByTournamentId(tournamentId).stream()
                .collect(Collectors.groupingBy(ClassicMatchData::ronda));
        int maxRound = byRound.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        return IntStream.rangeClosed(1, maxRound).mapToObj(round -> byRound.getOrDefault(round, List.of()).stream()
                        .sorted(Comparator.comparing(ClassicMatchData::partidoNumero))
                        .map(this::mapToBracketDto)
                        .toList())
                .toList();
    }

    public Optional<BracketMatchDto> getNextMatchForPlayer(Long playerId) {
        return matches.findByPlayerId(playerId).stream()
                .filter(match -> match.estado() == MatchStatus.PROGRAMADO)
                .filter(match -> Objects.nonNull(match.fechaProgramada())
                        && match.fechaProgramada().isAfter(LocalDateTime.now()))
                .min(Comparator.comparing(ClassicMatchData::fechaProgramada))
                .map(this::mapToBracketDto);
    }

    @Transactional
    public void generateInitialBracket(Long tournamentId, List<Long> playerIds) {
        MatchType type = requireTournamentType(tournamentId) == TournamentType.KING_OF_COURT
                ? MatchType.INDIVIDUAL
                : MatchType.PAREJAS;
        List<NewMatch> initialMatches = Stream.iterate(new Round(1, playerIds.size() / 2),
                        round -> round.matchCount() > 0, round -> new Round(round.number() + 1, round.matchCount() / 2))
                .flatMap(round -> generateRound(tournamentId, playerIds, type, round))
                .toList();

        matches.create(initialMatches);
        log.info("Сгенерирована сетка турнира {}, матчей: {}", tournamentId, initialMatches.size());
    }

    private static Stream<NewMatch> generateRound(Long tournamentId, List<Long> playerIds, MatchType type, Round round) {
        return IntStream.range(0, round.matchCount()).mapToObj(index -> new NewMatch(
                tournamentId, round.number(), index + 1, type,
                round.number() == 1 ? playerIds.get(index * 2) : null,
                round.number() == 1 ? playerIds.get(index * 2 + 1) : null));
    }

    @Transactional
    public void advanceWinner(Long matchId, Long winnerId) {
        ClassicMatchData current = matches.findById(matchId)
                .orElseThrow(() -> new RuntimeException("Partido no encontrado"));
        findNextMatch(current).ifPresent(next -> putWinnerInFirstFreeSlot(next, winnerId));
    }

    private void putWinnerInFirstFreeSlot(ClassicMatchData match, Long winnerId) {
        if (match.player1Id() == null) {
            matches.updatePlayers(match.id(), winnerId, match.player2Id());
        } else if (match.player2Id() == null) {
            matches.updatePlayers(match.id(), match.player1Id(), winnerId);
        }
    }

    private TournamentType requireTournamentType(Long tournamentId) {
        return matches.findTournamentType(tournamentId)
                .orElseThrow(() -> new RuntimeException("Torneo no encontrado"));
    }

    private Optional<ClassicMatchData> findNextMatch(ClassicMatchData match) {
        int nextRound = match.ronda() + 1;
        int nextMatchNumber = (int) Math.ceil(match.partidoNumero() / 2.0);
        return matches.findByPosition(match.tournamentId(), nextRound, nextMatchNumber);
    }

    private BracketMatchDto mapToBracketDto(ClassicMatchData match) {
        BracketMatchDto dto = matchMapper.toBracketDto(match);

        Optional.ofNullable(match.player1Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer1Nombre(player.nombre());
            dto.setPlayer1Apellido(player.apellido());
            dto.setPlayer1NombreCompleto(player.getNombreCompleto());
            dto.setPlayer1Email(player.email());
        });
        Optional.ofNullable(match.player2Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer2Nombre(player.nombre());
            dto.setPlayer2Apellido(player.apellido());
            dto.setPlayer2NombreCompleto(player.getNombreCompleto());
            dto.setPlayer2Email(player.email());
        });
        Optional.ofNullable(match.ganadorId()).flatMap(playerProfiles::findById)
                .ifPresent(player -> dto.setGanadorNombre(player.getNombreCompleto()));

        findNextMatch(match).ifPresent(next -> {
            dto.setSiguientePartidoId(next.id());
            dto.setSiguientePartidoRonda(next.ronda());
            dto.setSiguientePartidoNumero(next.partidoNumero());
        });

        return dto;
    }

    private record Round(int number, int matchCount) {
    }
}
