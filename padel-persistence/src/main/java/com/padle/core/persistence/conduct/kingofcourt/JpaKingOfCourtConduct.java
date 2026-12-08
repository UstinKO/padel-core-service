package com.padle.core.persistence.conduct.kingofcourt;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaKingOfCourtConduct implements KingOfCourtConduct {

    private final TournamentKingOfCourtRepository runs;
    private final KingOfCourtRoundRepository rounds;
    private final KingOfCourtCourtRepository courts;
    private final KingOfCourtMatchResultRepository results;
    private final KingOfCourtPlayerStatsRepository stats;
    private final TournamentRepository tournaments;
    private final PlayerRepository players;
    private final KingOfCourtConductMapper mapper;

    @Override
    public Optional<Event> event(long tournamentId) {
        return tournaments.findById(tournamentId).map(mapper::event);
    }

    @Override
    public Roster roster(long tournamentId) {
        var registrations = tournaments.getReferenceById(tournamentId).getRegistrations();
        List<Player> confirmed = registrations.stream()
                .filter(registration -> registration.getStatus() == RegistrationStatus.CONFIRMED)
                .map(TournamentRegistration::getPlayer)
                .map(mapper::player)
                .toList();
        long waitlistCount = registrations.stream()
                .filter(registration -> registration.getStatus() == RegistrationStatus.WAITLIST)
                .count();
        return new Roster(confirmed, waitlistCount);
    }

    @Override
    public Optional<Run> run(long kingId) {
        return runs.findById(kingId).map(mapper::run);
    }

    @Override
    public Optional<Run> preferredRun(long tournamentId) {
        return runs.findFirstByTournamentIdOrderByIsActiveDescIdDesc(tournamentId).map(mapper::run);
    }

    @Override
    public Optional<Run> viewRun(long tournamentId) {
        return runs.findAllByTournamentIdAndIsActiveTrue(tournamentId).stream().findFirst()
                .or(() -> runs.findAllByTournamentId(tournamentId).stream()
                        .filter(run -> Boolean.TRUE.equals(run.getIsFinished()))
                        .findFirst())
                .map(mapper::run);
    }

    @Override
    public List<Round> rounds(Run run) {
        // Отдельные выборки загружают игроков и команды без перемножения коллекций.
        courts.findPublicPlayers(run.getId());
        courts.findPublicTeams(run.getId());
        return rounds.findByTournamentKingOrderByRoundNumberAsc(runs.getReferenceById(run.getId())).stream()
                .map(round -> roundWithCourts(round, run))
                .toList();
    }

    @Override
    public Optional<Round> round(long roundId) {
        return rounds.findById(roundId)
                .map(round -> toRound(round, mapper.run(round.getTournamentKing())));
    }

    @Override
    public Optional<Court> court(Round round, int courtNumber) {
        return courts.findByRoundAndCourtNumber(rounds.getReferenceById(round.getId()), courtNumber)
                .map(court -> toCourt(court, round));
    }

    @Override
    public Optional<Result> result(long resultId) {
        return results.findById(resultId).map(result -> {
            var court = result.getCourt();
            var round = court.getRound();
            Round roundData = toRound(round, mapper.run(round.getTournamentKing()));
            return toResult(result, courtInRound(mapper.court(court), roundData));
        });
    }

    @Override
    public List<Result> resultsIn(Round round) {
        return results.findByCourtRoundId(round.getId()).stream()
                .map(result -> toResult(result, courtInRound(mapper.courtPosition(result.getCourt()), round)))
                .toList();
    }

    private Round roundWithCourts(KingOfCourtRound source, Run run) {
        Round round = toRound(source, run);
        round.setCourts(source.getCourts().stream().map(court -> toCourt(court, round)).toList());
        return round;
    }

    private Round toRound(KingOfCourtRound source, Run run) {
        Round round = mapper.round(source);
        round.setTournamentKing(run);
        return round;
    }

    private Court toCourt(KingOfCourtCourt source, Round round) {
        Court court = courtInRound(mapper.court(source), round);
        Optional.ofNullable(source.getResult()).ifPresent(result -> toResult(result, court));
        return court;
    }

    private Court courtInRound(Court court, Round round) {
        court.setRound(round);
        return court;
    }

    private Result toResult(KingOfCourtMatchResult source, Court court) {
        Result result = mapper.result(source);
        result.setCourt(court);
        court.setResult(result);
        return result;
    }

    @Override
    public boolean allResultsEntered(long roundId) {
        return courts.allResultsEntered(roundId);
    }

    @Override
    public int playerCount(long kingId) {
        return Math.toIntExact(stats.countByTournamentKingId(kingId));
    }

    @Override
    public Optional<Stats> playerStats(long kingId, long playerId) {
        return stats.findByTournamentKingIdAndPlayerId(kingId, playerId).map(mapper::stats);
    }

    @Override
    public List<Stats> ranking(long kingId) {
        return stats.findRanking(kingId).stream().map(mapper::stats).toList();
    }

    @Override
    public List<RawStats> rawStats(long kingId) {
        return stats.findRawStats(kingId);
    }

    @Override
    @Transactional
    public void saveRun(Run run) {
        var entity = new TournamentKingOfCourt();
        if (run.getId() == null) {
            entity.setTournament(tournaments.getReferenceById(run.getTournament().id()));
        } else {
            entity = runs.getReferenceById(run.getId());
        }
        mapper.updateRun(run, entity);
        var saved = runs.save(entity);
        run.setId(saved.getId());
        run.setCreatedAt(saved.getCreatedAt());
        run.setUpdatedAt(saved.getUpdatedAt());
    }

    @Override
    @Transactional
    public void saveRound(Round round) {
        if (round.getId() != null) {
            mapper.updateRound(round, rounds.getReferenceById(round.getId()));
            return;
        }
        var king = runs.getReferenceById(round.getTournamentKing().getId());
        var entity = new KingOfCourtRound();
        entity.setTournamentKing(king);
        mapper.updateRound(round, entity);
        var saved = rounds.save(entity);
        if (Hibernate.isInitialized(king.getRounds())) {
            king.getRounds().add(saved);
        }
        round.setId(saved.getId());
        round.setCreatedAt(saved.getCreatedAt());
    }

    @Override
    @Transactional
    public void createCourt(Court court) {
        var round = rounds.getReferenceById(court.getRound().getId());
        var entity = new KingOfCourtCourt();
        entity.setRound(round);
        entity.setCourtNumber(court.getCourtNumber());
        entity.setPlayers(new ArrayList<>(court.getPlayers().stream().map(this::playerReference).toList()));
        entity.setTeams(new ArrayList<>(court.getTeams().stream().map(team -> toTeam(team, entity)).toList()));
        var saved = courts.save(entity);
        if (Hibernate.isInitialized(round.getCourts())) {
            round.getCourts().add(saved);
        }
        court.setId(saved.getId());
    }

    private CourtTeam toTeam(Team team, KingOfCourtCourt court) {
        var entity = new CourtTeam();
        entity.setCourt(court);
        entity.setTeamNumber(team.teamNumber());
        entity.setPlayer1(playerReference(team.player1()));
        entity.setPlayer2(playerReference(team.player2()));
        return entity;
    }

    private PlayerPadel playerReference(Player player) {
        return players.getReferenceById(player.id());
    }

    @Override
    @Transactional
    public void saveResult(Result result) {
        var entity = new KingOfCourtMatchResult();
        if (result.getId() == null) {
            var court = courts.getReferenceById(result.getCourt().getId());
            entity.setCourt(court);
            court.setResult(entity);
        } else {
            entity = results.getReferenceById(result.getId());
        }
        entity.setWinner1(playerReference(result.getWinner1()));
        entity.setWinner2(playerReference(result.getWinner2()));
        entity.setLoser1(playerReference(result.getLoser1()));
        entity.setLoser2(playerReference(result.getLoser2()));
        entity.setWinnersScore(result.getWinnersScore());
        entity.setLosersScore(result.getLosersScore());
        result.setId(results.save(entity).getId());
    }

    @Override
    @Transactional
    public void savePlayerStats(long kingId, Stats playerStats) {
        var entity = new KingOfCourtPlayerStats();
        if (playerStats.getId() == null) {
            entity.setTournamentKing(runs.getReferenceById(kingId));
            entity.setPlayer(playerReference(playerStats.getPlayer()));
        } else {
            entity = stats.getReferenceById(playerStats.getId());
        }
        mapper.updateStats(playerStats, entity);
        playerStats.setId(stats.save(entity).getId());
    }

    @Override
    @Transactional
    public void resetRound(Round round) {
        var entity = rounds.getReferenceById(round.getId());
        for (var court : entity.getCourts()) {
            Optional.ofNullable(court.getResult()).ifPresent(result -> {
                court.setResult(null);
                results.delete(result);
            });
        }
        entity.setIsCompleted(false);
        entity.setCompletedAt(null);
        results.flush();
    }

    @Override
    @Transactional
    public void resetRun(long kingId, TournamentStatus tournamentStatus) {
        var king = runs.getReferenceById(kingId);
        stats.deleteAll(stats.findRanking(kingId));
        stats.flush();

        var persistedRounds = rounds.findByTournamentKingOrderByRoundNumberAsc(king);
        for (var round : persistedRounds) {
            king.getRounds().remove(round);
            rounds.delete(round);
        }
        rounds.flush();

        Tournament tournament = king.getTournament();
        tournament.setEstado(tournamentStatus);
        tournaments.save(tournament);
        runs.delete(king);
    }
}
