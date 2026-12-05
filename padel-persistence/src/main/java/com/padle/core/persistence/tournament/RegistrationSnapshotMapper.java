package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", uses = PlayerProfileMapper.class, injectionStrategy = InjectionStrategy.CONSTRUCTOR, unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RegistrationSnapshotMapper {
    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "tournamentNombre", source = "tournament.nombre")
    @Mapping(target = "mostrarNivel", source = "tournament.mostrarNivel")
    @Mapping(target = "needsReplacementInMain", expression = "java(row.needsReplacementInMain())")
    View toView(TournamentRegistration row);

    static Candidate cancellationCandidate(TournamentRegistration row) {
        Long partnerId = row.getPartner() == null ? null : row.getPartner().getId();
        return new Candidate(row.getId(), row.getTournament().getId(), row.getPlayer().getId(),
                row.getIsActive(), row.getCancellationVersion(), row.getStatus(), row.getRegistrationDate(),
                row.getPairBookingId(), partnerId);
    }

    static RegistrationPairPositions.Entry pairPosition(TournamentRegistration row) {
        return new RegistrationPairPositions.Entry(row.getPlayer().getId(), row.getMainPlayerId(), row.getStatus());
    }
}
