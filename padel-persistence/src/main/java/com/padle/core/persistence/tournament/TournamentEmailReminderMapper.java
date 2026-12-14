package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.TournamentEmailReminders.Candidate;
import com.padle.core.application.tournament.TournamentEmailReminders.Recipient;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", uses = PlayerProfileMapper.class, injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface TournamentEmailReminderMapper {
    @Mapping(target = "name", source = "nombre")
    @Mapping(target = "type", source = "tipo")
    @Mapping(target = "startTime", source = "horaInicio")
    Candidate candidate(Tournament tournament);

    Recipient recipient(TournamentRegistration registration);
}
