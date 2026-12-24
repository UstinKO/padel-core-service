package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
class ConductHistoryHelpFixtures {
    private final RoundRobinHelpFixtures fixtures;
    private final TournamentRepository events;
    private final TournamentRegistrationRepository registrations;
    private final KingOfCourtService kings;
    private final TournamentConductHistory history;
    private final EntityManager entityManager;

    record Event(long id, long checkpoint, long baseline, long latest, long king) {}
    record Account(Owner owner, Event ready, Event blocked, Event cancelled, long empty, long roundRobin) {}

    Account account(OwnerRole role, String password) {
        var owner = fixtures.owner(role, password);
        var ready = initialized(owner);
        var blocked = initialized(owner);
        var changed = registrations.findByTournamentId(blocked.id()).get(0);
        changed.setStatus(RegistrationStatus.CANCELLED);
        registrations.saveAndFlush(changed);
        var cancelled = initialized(owner);
        var cancelledEvent = events.findById(cancelled.id()).orElseThrow();
        cancelledEvent.setEstado(TournamentStatus.CANCELADO);
        events.saveAndFlush(cancelledEvent);
        var roundRobin = fixtures.event(owner);
        fixtures.initialize(roundRobin, RoundRobinScoringMode.POINTS);
        return new Account(owner, ready, blocked, cancelled, fixtures.event(owner).getId(), roundRobin.getId());
    }

    private Event initialized(Owner owner) {
        Tournament event = fixtures.event(owner);
        event.setTipo(TournamentType.KING_OF_COURT);
        event.setModalidad(Modalidad.INDIVIDUAL);
        events.saveAndFlush(event);
        entityManager.clear();
        var king = kings.initializeTournament(owner, event.getId(), 2, 0);
        var state = kings.getCurrentState(king.getId());
        var court = state.getCourts().get(0);
        List<Long> winners = court.getTeams().get(0).getPlayers().stream().map(player -> player.getId()).toList();
        List<Long> losers = court.getTeams().get(1).getPlayers().stream().map(player -> player.getId()).toList();
        kings.saveMatchResult(state.getCurrentRoundId(), 1, winners, losers, 12, 9, true);
        kings.resetRound(state.getCurrentRoundId());
        var versions = history.list(event.getId(), owner);
        long checkpoint = versions.stream().filter(v -> v.action() == ConductAction.CHECKPOINT_RESET_ROUND).findFirst().orElseThrow().id();
        long baseline = versions.stream().filter(v -> v.action() == ConductAction.BASELINE).findFirst().orElseThrow().id();
        return new Event(event.getId(), checkpoint, baseline, history.revision(event.getId()), king.getId());
    }
}
