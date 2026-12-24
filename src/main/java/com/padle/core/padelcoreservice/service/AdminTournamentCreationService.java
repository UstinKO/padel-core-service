package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminTournamentCreation;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminTournamentCreationService implements AdminTournamentCreation {
    private final TournamentService tournaments;
    private final CanchaBookingSettingsService settings;

    @Transactional
    public TournamentDto create(TournamentDto input, Owner actor) {
        if (input.getCanchaBookingCopySourceId() != null) {
            settings.assertCopySource(input.getCanchaBookingCopySourceId(), actor);
        }
        var created = tournaments.createTournament(input, actor.getId());
        if (input.getCanchaBookingCopySourceId() != null) {
            settings.copy(input.getCanchaBookingCopySourceId(), created.getId(), actor);
        }
        return created;
    }
}
