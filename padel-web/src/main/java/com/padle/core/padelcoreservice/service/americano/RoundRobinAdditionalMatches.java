package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.web.conduct.americano.RoundRobinAdditionalActions;
import java.util.List;
import com.padle.core.application.roundrobin.RoundRobinMatchCommands.Placement;
import com.padle.core.application.roundrobin.RoundRobinMatchCommands;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.dto.americano.*;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.conduct.history.ConductChange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoundRobinAdditionalMatches implements RoundRobinAdditionalActions {
    private final TournamentCardStore tournaments;
    private final RoundRobinStorage storage;
    private final RoundRobinMatchCommands matchCommands;

    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public Match add(Long tournamentId, RoundRobinAdditionalMatchRequest request) {
        var tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        var placement = new Placement(request.requestId(), request.team1Id(), request.team2Id(),
                request.courtNumber(), request.placementStart(), request.label());
        return ConductCommandErrors.translate(() -> matchCommands.addPlacement(tournament, placement));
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
