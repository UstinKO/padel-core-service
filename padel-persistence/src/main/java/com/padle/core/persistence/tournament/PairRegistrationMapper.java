package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.PairRegistration;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import org.mapstruct.BeanMapping;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", uses = PlayerProfileMapper.class, injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        unmappedTargetPolicy = ReportingPolicy.ERROR)
interface PairRegistrationMapper {
    @Mapping(target = "tournament", expression = "java(TournamentStorageMapper.INSTANCE.snapshot(row.getTournament()))")
    @Mapping(target = "terms", source = "row")
    PairRegistration snapshot(TournamentRegistration row);

    @Mapping(target = "version", source = "pairTermsVersion")
    @Mapping(target = "acceptedAt", source = "pairTermsAcceptedAt")
    @Mapping(target = "acceptedBy", source = "pairTermsAcceptedBy")
    @Mapping(target = "pricePerPlayer", source = "pairTermsPricePerPlayer")
    @Mapping(target = "currency", source = "pairTermsCurrency")
    @Mapping(target = "freeUntil", source = "pairTermsFreeUntil")
    @Mapping(target = "lateFraction", source = "pairTermsLateFraction")
    PairRegistration.Terms terms(TournamentRegistration row);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "pairTermsVersion", source = "version")
    @Mapping(target = "pairTermsAcceptedAt", source = "acceptedAt")
    @Mapping(target = "pairTermsAcceptedBy", source = "acceptedBy")
    @Mapping(target = "pairTermsPricePerPlayer", source = "pricePerPlayer")
    @Mapping(target = "pairTermsCurrency", source = "currency")
    @Mapping(target = "pairTermsFreeUntil", source = "freeUntil")
    @Mapping(target = "pairTermsLateFraction", source = "lateFraction")
    void applyTerms(PairRegistration.Terms terms, @MappingTarget TournamentRegistration row);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tournament", ignore = true)
    @Mapping(target = "player", ignore = true)
    @Mapping(target = "partner", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    @Mapping(target = "cancellationVersion", ignore = true)
    @Mapping(target = "cancellationDate", ignore = true)
    @Mapping(target = "cancellationReason", ignore = true)
    @Mapping(target = "invitationAttempts", ignore = true)
    @Mapping(target = "attended", ignore = true)
    @Mapping(target = "attendedAt", ignore = true)
    @Mapping(target = "partnerAttended", ignore = true)
    @Mapping(target = "partnerAttendedAt", ignore = true)
    @Mapping(target = "participationConfirmed", ignore = true)
    @Mapping(target = "payments", ignore = true)
    @Mapping(target = "soloReminderSent", ignore = true)
    @Mapping(target = "lateArrival", ignore = true)
    @Mapping(target = "finalReminderSent", ignore = true)
    @Mapping(target = "pairTermsVersion", source = "terms.version")
    @Mapping(target = "pairTermsAcceptedAt", source = "terms.acceptedAt")
    @Mapping(target = "pairTermsAcceptedBy", source = "terms.acceptedBy")
    @Mapping(target = "pairTermsPricePerPlayer", source = "terms.pricePerPlayer")
    @Mapping(target = "pairTermsCurrency", source = "terms.currency")
    @Mapping(target = "pairTermsFreeUntil", source = "terms.freeUntil")
    @Mapping(target = "pairTermsLateFraction", source = "terms.lateFraction")
    void apply(PairRegistration source, @MappingTarget TournamentRegistration row);
}
