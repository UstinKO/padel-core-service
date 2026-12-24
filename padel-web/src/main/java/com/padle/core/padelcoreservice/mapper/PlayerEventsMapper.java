package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.registration.PlayerEventOverview.Event;
import com.padle.core.application.registration.PlayerEventHistory;
import com.padle.core.application.registration.PlayerEventRegistrations;
import com.padle.core.application.clubs.ClubDetails;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.OffsetDateTime;
import java.time.ZoneId;

@Mapper(componentModel = "spring")
public interface PlayerEventsMapper extends PlayerEventHistory.Projection {
    @Mapping(target = "id", source = "tournament.id")
    @Mapping(target = "clubName", source = "club.name")
    @Mapping(target = "name", source = "tournament.nombre")
    @Mapping(target = "type", source = "tournament.tipo")
    @Mapping(target = "status", source = "tournament.estado")
    @Mapping(target = "modality", source = "tournament.modalidad")
    @Mapping(target = "gender", source = "tournament.generoFormato")
    @Mapping(target = "level", source = "tournament.categoriaNivel")
    @Mapping(target = "startsAt", source = "tournament")
    Event event(PlayerEventRegistrations.Event tournament, ClubDetails club);

    default OffsetDateTime startsAt(PlayerEventRegistrations.Event tournament) {
        return tournament.fechaInicio().atTime(tournament.horaInicio())
                .atZone(ZoneId.of(tournament.timeZone())).toOffsetDateTime();
    }
}
