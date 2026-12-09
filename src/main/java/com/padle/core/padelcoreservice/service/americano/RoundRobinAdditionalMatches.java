package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import java.time.LocalDateTime;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;

import com.padle.core.padelcoreservice.dto.americano.*;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.padle.core.padelcoreservice.service.americano.RoundRobinRules.fail;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoundRobinAdditionalMatches {
    private final TournamentCardStore tournaments;
    private final RoundRobinStorage storage;

    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public Match add(Long tournamentId, RoundRobinAdditionalMatchRequest request) {
        var tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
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
                .orElseThrow(() -> new ResourceNotFoundException("Team not found"));
    }

    private void validateRequest(RoundRobinAdditionalMatchRequest request, Team first,
                                 Team second, Round config, List<Match> all) {
        if (first.getId().equals(second.getId())) fail("same_team");
        if (request.courtNumber() < 1 || request.courtNumber() > config.getCourts()) fail("court");
        var ids = Set.of(first.getId(), second.getId());
        if (all.stream().filter(RoundRobinRules::additional).filter(Match::isActive)
                .anyMatch(m -> m.getCourtNumber().equals(request.courtNumber())
                        || ids.contains(m.getTeam1Id()) || ids.contains(m.getTeam2Id()))) fail("busy");
        if (request.placementStart() == null) return;
        var count = storage.teams(config.getTournamentId()).size();
        if (request.placementStart() < 1 || request.placementStart() >= count) fail("placement");
        if (all.stream().filter(RoundRobinRules::additional).filter(m -> m.getPlacementStart() != null)
                .anyMatch(m -> Math.abs(m.getPlacementStart() - request.placementStart()) <= 1
                        || ids.contains(m.getTeam1Id()) || ids.contains(m.getTeam2Id()))) fail("placement_conflict");
    }

    private Match save(TournamentCard tournament, RoundRobinAdditionalMatchRequest request,
                               Team first, Team second, Round config) {
        var round = Round.builder().tournamentId(tournament.id())
                .roundNumber(storage.maxRoundNumber(tournament.id()).orElseThrow() + 1)
                .phase(TournamentPhase.PLACEMENT).scoringMode(RoundRobinRules.mode(config))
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

    public List<RoundRobinAdditionalMatchDto> list(Long tournamentId) {
        var indexed = storage.teams(tournamentId).stream()
                .collect(java.util.stream.Collectors.toMap(Team::getId, t -> t));
        return storage.additionalMatches(tournamentId).stream().map(m -> {
            var first = indexed.get(m.getTeam1Id());
            var second = indexed.get(m.getTeam2Id());
            return new RoundRobinAdditionalMatchDto(m.getId(), m.getPlacementStart(), m.getNote(), m.getCourtNumber(),
                    first.getId(), first.getTeamNumber(), first.getDisplayName(),
                    second.getId(), second.getTeamNumber(), second.getDisplayName(),
                    m.getTeam1Score(), m.getTeam2Score(), m.getStatus());
        }).toList();
    }
}
