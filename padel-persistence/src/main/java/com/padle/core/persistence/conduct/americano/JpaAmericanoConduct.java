package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaAmericanoConduct implements AmericanoConduct {
    private final AmericanoPlayerRepository players;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final TournamentRepository tournaments;
    private final PlayerRepository profiles;
    private final AmericanoConductMapper mapper;

    @Override
    public List<PlayerState> players(long tournamentId) {
        return players.findByTournamentId(tournamentId).stream().map(mapper::player).toList();
    }

    @Override
    public List<PlayerState> activePlayers(long tournamentId) {
        return players.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream().map(mapper::player).toList();
    }

    @Override
    public Optional<PlayerState> player(long tournamentId, long playerId) {
        return players.findByTournamentIdAndPlayerId(tournamentId, playerId).map(mapper::player);
    }

    @Override
    public List<PlayerState> activeRanking(long tournamentId) {
        return players.findActiveRanking(tournamentId).stream().map(mapper::player).toList();
    }

    @Override
    public boolean initialized(long tournamentId) {
        return players.existsByTournamentId(tournamentId);
    }

    @Override
    public int activePlayerCount(long tournamentId) {
        return players.countActivePlayers(tournamentId);
    }

    @Override
    public void addPlayers(List<PlayerState> roster) {
        players.saveAll(roster.stream().map(player -> {
            var row = AmericanoPlayer.builder()
                    .tournament(tournaments.getReferenceById(player.getTournamentId()))
                    .player(profiles.getReferenceById(player.getPlayer().id()))
                    .build();
            mapper.updatePlayer(player, row);
            return row;
        }).toList());
    }

    @Override
    public void savePlayer(PlayerState player) {
        mapper.updatePlayer(player, players.getReferenceById(player.getId()));
    }

    @Override
    public List<RoundState> rounds(long tournamentId) {
        return rounds.findByTournamentIdOrderByRoundNumberAsc(tournamentId).stream().map(mapper::round).toList();
    }

    @Override
    public Optional<RoundState> round(long roundId) {
        return rounds.findById(roundId).map(mapper::round);
    }

    @Override
    public Optional<MatchState> match(long matchId) {
        return matches.findById(matchId).map(mapper::match);
    }

    @Override
    public List<MatchState> matches(long tournamentId) {
        return matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream().map(mapper::match).toList();
    }

    @Override
    public List<MatchState> roundMatches(long roundId) {
        return matches.findByRoundIdOrderByMatchNumber(roundId).stream().map(mapper::match).toList();
    }

    @Override
    public List<MatchState> playerMatches(long tournamentId, long playerId) {
        return matches.findMatchesByPlayerAndTournament(profiles.getReferenceById(playerId), tournamentId)
                .stream().map(mapper::match).toList();
    }

    @Override
    public int maxRoundNumber(long tournamentId) {
        return rounds.findMaxRoundNumber(tournamentId).orElse(0);
    }

    @Override
    public int completedRoundCount(long tournamentId) {
        return rounds.countCompletedRounds(tournamentId);
    }

    @Override
    public int completedMatchCount(long roundId) {
        return matches.countCompletedMatchesInRound(roundId);
    }

    @Override
    public RoundState addRound(RoundState round) {
        var row = AmericanoRound.builder()
                .tournament(tournaments.getReferenceById(round.getTournamentId()))
                .roundNumber(round.getRoundNumber())
                .isDoubles(round.getIsDoubles())
                .courts(round.getCourts())
                .note(round.getNote())
                .build();
        mapper.updateRound(round, row);
        round.setId(rounds.save(row).getId());
        return round;
    }

    @Override
    public void addMatches(long roundId, List<MatchState> schedule) {
        var round = rounds.getReferenceById(roundId);
        var saved = matches.saveAll(schedule.stream().map(match -> AmericanoMatch.builder()
                .round(round)
                .tournament(tournaments.getReferenceById(match.getTournamentId()))
                .matchNumber(match.getMatchNumber())
                .team1Player1(playerReference(match.getTeam1Player1()))
                .team1Player2(playerReference(match.getTeam1Player2()))
                .team2Player1(playerReference(match.getTeam2Player1()))
                .team2Player2(playerReference(match.getTeam2Player2()))
                .isDoubles(match.getIsDoubles())
                .status(match.getStatus())
                .courtNumber(match.getCourtNumber())
                .build()).toList());
        round.getMatches().addAll(saved);
    }

    @Override
    public void saveRound(RoundState round) {
        mapper.updateRound(round, rounds.getReferenceById(round.getId()));
    }

    @Override
    public void saveMatch(MatchState match) {
        mapper.updateMatch(match, matches.getReferenceById(match.getId()));
    }

    @Override
    public void finish(long tournamentId, AmericanoFinalOrder order) {
        var tournament = tournaments.getReferenceById(tournamentId);
        tournament.setEstado(TournamentStatus.FINALIZADO);
        tournament.setAmericanoFinalOrder(order);
    }

    private PlayerPadel playerReference(PlayerName player) {
        return player == null ? null : profiles.getReferenceById(player.id());
    }
}
