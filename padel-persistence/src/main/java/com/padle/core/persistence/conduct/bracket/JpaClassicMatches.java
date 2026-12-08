package com.padle.core.persistence.conduct.bracket;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
class JpaClassicMatches implements ClassicMatches {

    private final MatchRepository matches;
    private final TournamentRepository tournaments;
    private final ClassicMatchStorageMapper mapper;

    @Override
    public Optional<TournamentType> findTournamentType(Long tournamentId) {
        return tournaments.findById(tournamentId).map(Tournament::getTipo);
    }

    @Override
    public List<ClassicMatchData> findByTournamentId(Long tournamentId) {
        return toData(matches.findByTournamentId(tournamentId));
    }

    @Override
    public List<ClassicMatchData> findByPlayerId(Long playerId) {
        return toData(matches.findAllMatchesByPlayerId(playerId));
    }

    @Override
    public Optional<ClassicMatchData> findByPosition(Long tournamentId, int round, int matchNumber) {
        return matches.findByTournamentIdAndRondaAndPartidoNumero(tournamentId, round, matchNumber).map(mapper::toData);
    }

    @Override
    public Optional<ClassicMatchData> findById(Long matchId) {
        return matches.findById(matchId).map(mapper::toData);
    }

    @Override
    public List<ClassicMatchData> findByStatus(MatchStatus status) {
        return toData(matches.findByEstado(status));
    }

    @Override
    public List<ClassicMatchData> findUpcoming(int limit) {
        return toData(matches.findUpcomingMatches(limit));
    }

    @Override
    @Transactional
    public void create(List<NewMatch> initialMatches) {
        matches.saveAll(initialMatches.stream().map(mapper::newMatch).toList());
    }

    @Override
    @Transactional
    public ClassicMatchData saveResult(Long matchId, Result result) {
        Match match = matches.getReferenceById(matchId);
        mapper.applyResult(result, match);
        return mapper.toData(match);
    }

    @Override
    @Transactional
    public void updatePlayers(Long matchId, Long player1Id, Long player2Id) {
        Match match = matches.getReferenceById(matchId);
        match.setPlayer1Id(player1Id);
        match.setPlayer2Id(player2Id);
    }

    private List<ClassicMatchData> toData(List<Match> matches) {
        return matches.stream().map(mapper::toData).toList();
    }
}
