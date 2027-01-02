package com.padle.core.padelcoreservice.mapper;

import com.padle.core.web.discovery.PublicTournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.time.OffsetDateTime;
import java.time.LocalDateTime;
import java.util.Objects;

/** Маппинг {@link TournamentDto} → публичный DTO для мобильного клиента. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR, imports = EventSchedule.class)
public interface PublicTournamentMapper {
    default PublicTournamentDto toPublicDto(TournamentDto tournament, @Context String baseUrl) {
        return tournament == null ? null : toPublicDto(catalogEvent(tournament), baseUrl);
    }

    @Mapping(target = "details", source = "tournament")
    PublicTournamentCatalog.Event catalogEvent(TournamentDto tournament);

    TournamentListDetails.Details details(TournamentDto tournament);

    @Mapping(target = "name", source = "nombre")
    @Mapping(target = "club", source = "tournament", qualifiedByName = "toPublicClub")
    @Mapping(target = "type", source = "tipo")
    @Mapping(target = "modality", source = "modalidad")
    @Mapping(target = "gender", source = "generoFormato")
    @Mapping(target = "level", source = "categoriaNivel")
    @Mapping(target = "startsAt", expression = "java(toOffset(tournament.fechaInicio().atTime(tournament.horaInicio()), tournament.timeZone()))")
    @Mapping(target = "timeZone", expression = "java(EventSchedule.zone(tournament.timeZone()).getId())")
    @Mapping(target = "duration", source = "duracion")
    @Mapping(target = "price", source = "precio")
    @Mapping(target = "currency", source = "moneda")
    @Mapping(target = "status", source = "estado")
    @Mapping(target = "registrationOpen", expression = "java(tournament.registrationOpen())")
    @Mapping(target = "capacity", expression = "java(nonNegative(tournament.cupoMax()))")
    @Mapping(target = "capacityUnit", expression = "java(capacityUnit(tournament.modalidad()))")
    @Mapping(target = "occupied", expression = "java(nonNegative(tournament.details().inscritosActuales()))")
    @Mapping(target = "available", expression = "java(tournament.available())")
    @Mapping(target = "waitlistCount", expression = "java(nonNegative(tournament.details().waitlistCount()))")
    @Mapping(target = "cancellationDeadline", expression = "java(toOffset(tournament.deadlineCancelacion(), tournament.timeZone()))")
    @Mapping(target = "description", source = "infoDetallada")
    @Mapping(target = "websiteUrl", expression = "java(websiteUrl(baseUrl, tournament.id()))")
    @Mapping(target = "participants", ignore = true)
    @Mapping(target = "participantsVisible", ignore = true)
    PublicTournamentDto toPublicDto(PublicTournamentCatalog.Event tournament, @Context String baseUrl);

    @Named("toPublicClub")
    default PublicTournamentDto.Club toPublicClub(PublicTournamentCatalog.Event tournament) {
        return new PublicTournamentDto.Club(
                tournament.clubId(), tournament.details().clubNombre(), tournament.details().clubDireccion());
    }

    default OffsetDateTime toOffset(LocalDateTime value, String timeZone) {
        // MapStruct сохраняет null для отсутствующего дедлайна в nullable-поле публичного DTO.
        if (value == null) return null;
        return value.atZone(EventSchedule.zone(timeZone)).toOffsetDateTime();
    }

    @Named("nonNegative")
    default int nonNegative(Integer value) {
        return Math.max(0, Objects.requireNonNullElse(value, 0));
    }

    default PublicTournamentDto.CapacityUnit capacityUnit(Modalidad modality) {
        return modality == Modalidad.DOBLES ? PublicTournamentDto.CapacityUnit.PAIRS : PublicTournamentDto.CapacityUnit.PLAYERS;
    }

    default String websiteUrl(String baseUrl, Long tournamentId) {
        return baseUrl.replaceAll("/+$", "") + "/torneo/" + tournamentId;
    }
}
