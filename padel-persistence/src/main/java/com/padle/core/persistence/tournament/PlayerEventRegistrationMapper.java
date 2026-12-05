package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.PlayerEventRegistrations.ActivePayment;
import com.padle.core.application.registration.PlayerEventRegistrations.Event;
import com.padle.core.application.registration.PlayerEventRegistrations.Registration;
import com.padle.core.application.registration.PlayerEventRegistrations.ReviewRegistration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface PlayerEventRegistrationMapper {

    Event event(Tournament tournament);

    @Mapping(target = "partnerName", source = "partner.nombreCompleto")
    @Mapping(target = "queueTime", expression = "java(row.queueTime())")
    @Mapping(target = "replacementNeeded", expression = "java(row.needsReplacementInMain())")
    @Mapping(target = "acceptedTerms", expression = "java(row.hasAcceptedPairTerms())")
    Registration registration(TournamentRegistration row);

    @Mapping(target = "acceptedTerms", expression = "java(row.hasAcceptedPairTerms())")
    @Mapping(target = "playerId", source = "player.id")
    @Mapping(target = "playerName", source = "player.nombreCompleto")
    @Mapping(target = "guestAccount", source = "player.guestAccount")
    @Mapping(target = "testTournament", source = "tournament.testTournament")
    ReviewRegistration reviewRegistration(TournamentRegistration row);

    @Mapping(target = "registrationId", source = "registration.id")
    ActivePayment activePayment(Payment payment);

}
