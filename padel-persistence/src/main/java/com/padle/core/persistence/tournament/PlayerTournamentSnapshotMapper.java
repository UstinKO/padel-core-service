package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.PlayerTournamentReads.Registration;
import com.padle.core.application.tournament.PlayerTournamentReads.TournamentSnapshot;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface PlayerTournamentSnapshotMapper {

    @Mapping(target = "cancellationDeadlineFormatted", source = "formattedCancellationDeadline")
    TournamentSnapshot tournament(Tournament tournament);

    @Mapping(target = "replacementNeeded", expression = "java(row.needsReplacementInMain())")
    Registration registration(TournamentRegistration row);
}
