package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.KingOfCourtInstances;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.live.PublicLiveData;
import com.padle.core.application.conduct.live.PublicLiveData.Event;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.Format;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.Phase;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.State;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicEventStateService {
    private final PublicLiveData data;
    private final KingOfCourtInstances kings;

    public State state(TournamentDto event) {
        return state(event.getId(), event.getTipo(), event.getModalidad(), event.getEstado());
    }

    public State liveState(Event event) {
        return state(event.id(), event.type(), event.modality(), event.status());
    }

    private State state(Long id, TournamentType type, Modalidad modality, TournamentStatus status) {
        var state = switch (type) {
            case KING_OF_COURT -> kingState(id);
            case AMERICANO -> modality == Modalidad.DOBLES ? pairState(id) : americanoState(id);
            case AMERICANO_TEAMS -> pairState(id);
            case CANCHA_ABIERTA -> new State(Format.CANCHA_ABIERTA, Phase.NOT_STARTED, "");
            case PADEL_CLINIC -> new State(Format.PADEL_CLINIC, Phase.NOT_STARTED, "");
        };
        var phase = switch (status) {
            case CANCELADO -> Phase.CANCELLED;
            case FINALIZADO -> Phase.FINISHED;
            default -> state.phase();
        };
        return new State(state.format(), phase, state.livePath());
    }

    private State americanoState(Long id) {
        var initialized = data.hasAmericanoPlayers(id);
        return new State(Format.AMERICANO, initialized ? Phase.LIVE : Phase.NOT_STARTED,
                initialized ? "/tournaments/americano/" + id : "");
    }

    private State kingState(Long id) {
        return kings.preferredStatus(id)
                .map(king -> new State(Format.KING_OF_COURT,
                        king.finished() ? Phase.FINISHED
                                : king.active() ? Phase.LIVE : Phase.NOT_STARTED,
                        "/torneo/" + id + "/king-of-court"))
                .orElseGet(() -> new State(Format.KING_OF_COURT, Phase.NOT_STARTED, ""));
    }

    private State pairState(Long id) {
        if (data.hasRoundsInPhase(id, TournamentPhase.PLAYOFF)) {
            return new State(Format.TEAM_PLAYOFF, Phase.PLAYOFF, "/tournaments/team-playoff/" + id);
        }
        if (data.hasRoundsInPhase(id, TournamentPhase.QUALIFICATION)) {
            return new State(Format.TEAM_PLAYOFF, Phase.QUALIFICATION, "/tournaments/team-playoff/" + id);
        }
        if (data.hasRoundRobinRounds(id)) {
            return new State(Format.TEAM_AMERICANO, Phase.LIVE, "/tournaments/team-americano/" + id);
        }
        return new State(Format.TEAM_PAIRS, Phase.NOT_STARTED, "");
    }
}
