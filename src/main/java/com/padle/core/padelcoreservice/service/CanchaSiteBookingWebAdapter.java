package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.web.registration.CanchaSiteBooking.Confirmed;
import com.padle.core.web.registration.CanchaSiteBooking.Review;
import com.padle.core.web.registration.CanchaSiteBooking.SavedPrice;
import com.padle.core.web.registration.CanchaSiteBooking.View;
import com.padle.core.web.registration.CanchaSiteBookingActions;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class CanchaSiteBookingWebAdapter implements CanchaSiteBookingActions {
    private final CanchaSiteBookingService booking;

    @Override
    public View read(long eventId, @Nullable Object principal) {
        return booking.read(eventId, SecurityUtils.playerPrincipal(principal).map(PlayerPrincipal::getId).orElse(0L));
    }

    @Override
    public Review review(long eventId, Object principal, String tariffCode) {
        return booking.review(eventId, ((PlayerPrincipal) principal).getId(), tariffCode);
    }

    @Override
    public Confirmed confirm(long eventId, Object principal, UUID token) {
        try {
            return booking.confirm(eventId, ((PlayerPrincipal) principal).getId(), token);
        } catch (TournamentRegistrationException exception) {
            throw new RegistrationChanged(exception.getMessage(), exception);
        }
    }

    @Override
    public List<SavedPrice> ownPrices(Object principal) {
        return booking.ownPrices(((PlayerPrincipal) principal).getId());
    }

    @Override
    public List<SavedPrice> organizerPrices(long eventId, @Nullable Object principal) {
        return booking.organizerPrices(eventId, principal instanceof Owner owner ? owner : null);
    }
}
