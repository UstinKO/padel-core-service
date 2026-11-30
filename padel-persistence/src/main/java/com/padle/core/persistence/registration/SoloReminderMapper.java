package com.padle.core.persistence.registration;

import com.padle.core.application.registration.SoloRegistrationReminders.Candidate;
import com.padle.core.application.registration.SoloRegistrationReminders.FinalReminder;
import com.padle.core.application.registration.SoloRegistrationReminders.PartnerData;
import com.padle.core.persistence.tournament.TournamentRegistration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface SoloReminderMapper {
    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "registrationId", source = "id")
    Candidate candidate(TournamentRegistration row);

    @Mapping(target = "email", source = "player.email")
    @Mapping(target = "fullName", source = "player.nombreCompleto")
    @Mapping(target = "locale", source = "player.locale")
    @Mapping(target = "tournamentName", source = "tournament.nombre")
    @Mapping(target = "date", source = "tournament.fechaInicio")
    @Mapping(target = "deadline", expression = "java(row.getTournament().calculateDefaultDeadline())")
    @Mapping(target = "clubId", source = "tournament.clubId")
    PartnerData partnerData(TournamentRegistration row);

    @Mapping(target = "email", source = "player.email")
    @Mapping(target = "firstName", source = "player.nombre")
    @Mapping(target = "locale", source = "player.locale")
    @Mapping(target = "tournamentName", source = "tournament.nombre")
    @Mapping(target = "time", source = "tournament.horaInicio")
    @Mapping(target = "clubId", source = "tournament.clubId")
    @Mapping(target = "actionToken", source = "partnerActionToken")
    FinalReminder finalReminder(TournamentRegistration row);
}
