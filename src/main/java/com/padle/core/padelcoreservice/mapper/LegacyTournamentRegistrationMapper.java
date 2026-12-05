package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.persistence.tournament.TournamentRegistration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Переходная точка входа для операций, ещё работающих с сущностью регистрации. */
@Component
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
