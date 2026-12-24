package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.persistence.tournament.TournamentRegistration;
import lombok.RequiredArgsConstructor;

/** Преобразует тестовую сущность регистрации в DTO через рабочий маппер. */
@RequiredArgsConstructor
public class LegacyTournamentRegistrationMapper {
    private final RegistrationSnapshotMapper snapshots;
    private final TournamentRegistrationMapper mapper;

    public TournamentRegistrationDto toDto(TournamentRegistration row) {
        return mapper.toDto(snapshots.toView(row));
    }

    public LookingForPartnerDto toLookingDto(TournamentRegistration row) {
        return mapper.toLookingDto(snapshots.toView(row));
    }
}
