package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.application.tournament.TournamentListDetails.Details;
import com.padle.core.application.tournament.TournamentListDetails.Key;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface CatalogEventMapper {
    Key key(Tournament tournament);

    @Mapping(target = "details", source = "details")
    Event event(Tournament tournament, Details details);
}
