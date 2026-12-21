package com.padle.core.padelcoreservice.controller;

import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.web.registration.ReserveActions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class ReserveActionsWebAdapter implements ReserveActions {
    private final DoubleTournamentRegistrationService registrations;

    @Override
    public void confirmReserveStillActive(String token) {
        try {
            registrations.confirmReserveStillActive(token);
        } catch (TournamentRegistrationException e) {
            throw new Rejected(e.getMessage(), e);
        }
    }

    @Override
    public Preview previewReserveCancellation(String token) {
        try {
            return registrations.previewReserveCancellation(token);
        } catch (TournamentRegistrationException e) {
            throw new Rejected(e.getMessage(), e);
        }
    }

    @Override
    public void cancelReserveByToken(String token) {
        try {
            registrations.cancelReserveByToken(token);
        } catch (TournamentRegistrationException e) {
            throw new Rejected(e.getMessage(), e);
        }
    }
}
