package com.padle.core.application.roundrobin;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.padle.core.application.roundrobin.RoundRobinScoring.fail;

/** Запись круговых и дополнительных матчей в транзакции проведения. */
public final class RoundRobinMatchCommands {
    private static final System.Logger LOG = System.getLogger(RoundRobinMatchCommands.class.getName());

    private final RoundRobinStorage storage;
    private final RoundRobinPositionCommand positions;

    public RoundRobinMatchCommands(RoundRobinStorage storage, RoundRobinPositionCommand positions) {
        this.storage = storage;
        this.positions = positions;
    }

    public record Placement(UUID requestId, Long team1Id, Long team2Id, Integer courtNumber,
                            Integer placementStart, String label) {
    }

    public Match recordResult(Match match, int team1Score, int team2Score) {
        Long tournamentId = match.getTournamentId();
        boolean initialized = storage.hasCircleRounds(tournamentId) && !storage.teams(tournamentId).isEmpty();
        boolean placement = RoundRobinScoring.additional(match);
        if (!initialized || match.getRound().getPhase() != null && !placement) {
            fail("format");
        }
        RoundRobinScoring.validateScore(match, team1Score, team2Score);

        if (match.isCompleted()) {
            if (Objects.equals(match.getTeam1Score(), team1Score) && Objects.equals(match.getTeam2Score(), team2Score)) {
                return match;
            }
            if (!placement) updateTeamStats(match, -1);
        }

        match.complete(team1Score, team2Score, LocalDateTime.now());
        storage.saveResult(match);

        // Применяем новый результат
        if (!placement) updateTeamStats(match, 1);

        // Автозавершение раунда
        tryAutoCompleteRound(match.getRound().getId());

        return match;
    }

    private void updateTeamStats(Match match, int direction) {
        updateTeamStats(match, match.getTeam1Player1(), match.getTeam1Score(), match.getTeam2Score(), direction);
        updateTeamStats(match, match.getTeam2Player1(), match.getTeam2Score(), match.getTeam1Score(), direction);
    }

    private void updateTeamStats(Match match, PlayerName player, int scored, int conceded, int direction) {
        if (player == null) {
            return;
        }
        storage.teamByPlayer(match.getTournamentId(), player.id()).ifPresent(team -> {
            RoundRobinScoring.apply(team, scored, conceded, RoundRobinScoring.mode(match.getRound()), direction);
            storage.saveStatistics(team);
        });
    }

    private void tryAutoCompleteRound(Long roundId) {
        storage.round(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .ifPresent(round -> {
                    long completed = storage.completedMatches(roundId);
                    if (completed == storage.totalMatches(roundId)) {
                        round.complete(LocalDateTime.now());
                        storage.saveRound(round);
                        positions.update(round.getTournamentId());
                        LOG.log(System.Logger.Level.INFO, "Раунд {0} завершён автоматически", round.getRoundNumber());
                    }
                });
    }

    public Match addPlacement(TournamentCard tournament, Placement request) {
        Long tournamentId = tournament.id();
        var all = storage.matches(tournamentId);
        var previous = all.stream().filter(m -> request.requestId().equals(m.getRoundRobinRequestId())).findFirst();
        if (previous.isPresent()) {
            var saved = previous.orElseThrow();
            if (!Objects.equals(saved.getTeam1Id(), request.team1Id())
                    || !Objects.equals(saved.getTeam2Id(), request.team2Id())
                    || !Objects.equals(saved.getCourtNumber(), request.courtNumber())
                    || !Objects.equals(saved.getPlacementStart(), request.placementStart())) fail("request_conflict");
            return saved;
        }
        var circle = storage.rounds(tournamentId).stream()
                .filter(r -> r.getPhase() == null).toList();
        if (circle.isEmpty() || circle.stream().anyMatch(r -> !r.isCompleted())) fail("unfinished_circle");
        if (tournament.fields().estado() == TournamentStatus.FINALIZADO
                || tournament.fields().estado() == TournamentStatus.CANCELADO) fail("finished");
        var config = circle.get(0);
        var first = team(tournamentId, request.team1Id());
        var second = team(tournamentId, request.team2Id());
        validateRequest(request, first, second, config, all);
        return save(tournament, request, first, second, config);
    }

    private Team team(Long tournamentId, Long id) {
        return storage.team(id).filter(t -> t.getTournamentId().equals(tournamentId))
                .filter(t -> t.getStatus() == AmericanoPlayerStatus.ACTIVE)
                .orElseThrow(() -> ConductCommandFailure.notFound("Team not found"));
    }

    private void validateRequest(Placement request, Team first,
                                 Team second, Round config, List<Match> all) {
        if (first.getId().equals(second.getId())) fail("same_team");
        if (request.courtNumber() < 1 || request.courtNumber() > config.getCourts()) fail("court");
        var ids = Set.of(first.getId(), second.getId());
        if (all.stream().filter(RoundRobinScoring::additional).filter(Match::isActive)
                .anyMatch(m -> m.getCourtNumber().equals(request.courtNumber())
                        || ids.contains(m.getTeam1Id()) || ids.contains(m.getTeam2Id()))) fail("busy");
        if (request.placementStart() == null) return;
        var count = storage.teams(config.getTournamentId()).size();
        if (request.placementStart() < 1 || request.placementStart() >= count) fail("placement");
        if (all.stream().filter(RoundRobinScoring::additional).filter(m -> m.getPlacementStart() != null)
                .anyMatch(m -> Math.abs(m.getPlacementStart() - request.placementStart()) <= 1
                        || ids.contains(m.getTeam1Id()) || ids.contains(m.getTeam2Id()))) fail("placement_conflict");
    }

    private Match save(TournamentCard tournament, Placement request,
                               Team first, Team second, Round config) {
        var round = Round.builder().tournamentId(tournament.id())
                .roundNumber(storage.maxRoundNumber(tournament.id()).orElseThrow() + 1)
                .phase(TournamentPhase.PLACEMENT).scoringMode(RoundRobinScoring.mode(config))
                .pointsPerMatch(config.getPointsPerMatch()).courts(config.getCourts()).build();
        round.start(LocalDateTime.now());
        storage.addRound(round);
        var match = Match.builder().round(round).tournamentId(tournament.id()).matchNumber(1)
                .team1Id(first.getId()).team2Id(second.getId())
                .team1Player1(first.getPlayer1()).team1Player2(first.getPlayer2())
                .team2Player1(second.getPlayer1()).team2Player2(second.getPlayer2())
                .courtNumber(request.courtNumber()).placementStart(request.placementStart())
                .note(Objects.requireNonNullElse(request.label(), "").strip())
                .roundRobinRequestId(request.requestId()).build();
        match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        match.setStartedAt(LocalDateTime.now());
        return storage.addMatch(match);
    }

}
