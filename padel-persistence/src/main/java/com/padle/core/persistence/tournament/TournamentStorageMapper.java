package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.TournamentCard;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

@Mapper(unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface TournamentStorageMapper {
    TournamentStorageMapper INSTANCE = Mappers.getMapper(TournamentStorageMapper.class);

    @Mapping(target = "fields", source = "tournament")
    @Mapping(target = "cancellationDeadlineFormatted", source = "formattedCancellationDeadline")
    TournamentCard snapshot(Tournament tournament);

    @Mapping(target = "contact", source = "tournament")
    TournamentCard.Fields fields(Tournament tournament);

    TournamentCard.Contact contact(Tournament tournament);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "ownerId", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    @Mapping(target = "isActive", ignore = true)
    @Mapping(target = "testTournament", ignore = true)
    @Mapping(target = "americanoFinalOrder", ignore = true)
    @Mapping(target = "pairTermsVersion", ignore = true)
    @Mapping(target = "pairReminderSentAt", ignore = true)
    @Mapping(target = "startReminderSentAt", ignore = true)
    @Mapping(target = "teamWaitingStartAt", ignore = true)
    @Mapping(target = "teamWaitingFinishedAt", ignore = true)
    @Mapping(target = "registrations", ignore = true)
    @Mapping(target = "contactoOrganizador", source = "contact.contactoOrganizador")
    @Mapping(target = "organizerName", source = "contact.organizerName")
    @Mapping(target = "organizerPhone", source = "contact.organizerPhone")
    @Mapping(target = "organizerCountry", source = "contact.organizerCountry")
    @Mapping(target = "organizerContactOriginal", source = "contact.organizerContactOriginal")
    void apply(TournamentCard.Fields source, @MappingTarget Tournament target);
}
