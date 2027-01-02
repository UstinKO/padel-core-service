package com.padle.core.web.registration;

import com.padle.core.application.registration.CanchaSiteBookings;
import com.padle.core.application.registration.IndividualEnrollment;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.CanchaBookingMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.web.admin.AdminTournamentAccess;
import com.padle.core.web.registration.CanchaSiteBooking.Confirmed;
import com.padle.core.web.registration.CanchaSiteBooking.Review;
import com.padle.core.web.registration.CanchaSiteBooking.SavedPrice;
import com.padle.core.web.registration.CanchaSiteBooking.View;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
class CanchaSiteBookingWebAdapter implements CanchaSiteBookingActions {
    private final CanchaSiteBookings booking;
    private final CanchaBookingMapper mapper;
    private final AdminTournamentAccess access;

    @Override
    public View read(long eventId, @Nullable Object principal) {
        long playerId = SecurityUtils.playerPrincipal(principal).map(PlayerPrincipal::getId).orElse(0L);
        return mapper.view(call(() -> booking.read(eventId, playerId)));
    }

    @Override
    public List<SavedPrice> ownPrices(Object principal) {
        return booking.ownPrices(((PlayerPrincipal) principal).getId()).stream().map(mapper::price).toList();
    }

    @Override
    public List<SavedPrice> organizerPrices(long eventId, @Nullable Object principal) {
        var actor = principal instanceof Owner owner ? owner : null;
        return booking.organizerPrices(eventId, id -> access.assertCanManageTournament(actor, id))
                .stream().map(mapper::price).toList();
    }

    @Override
    public Review review(long eventId, Object principal, String tariffCode) {
        long playerId = ((PlayerPrincipal) principal).getId();
        return mapper.review(call(() -> booking.review(eventId, playerId, tariffCode)));
    }

    @Override
    public Confirmed confirm(long eventId, Object principal, UUID token) {
        try {
            long playerId = ((PlayerPrincipal) principal).getId();
            return mapper.confirmed(call(() -> booking.confirm(eventId, playerId, token)));
        } catch (TournamentRegistrationException exception) {
            throw new RegistrationChanged(exception.getMessage(), exception);
        }
    }

    private <T> T call(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (IndividualEnrollment.Missing missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        } catch (CanchaSiteBookings.Rejected rejected) {
            throw switch (rejected.problem()) {
                case FORBIDDEN -> new AccessDeniedException("Forbidden");
                case CHANGED -> new CanchaSiteBookingException(CanchaSiteBookingException.Code.CHANGED);
                case UNAVAILABLE -> new CanchaSiteBookingException(CanchaSiteBookingException.Code.UNAVAILABLE);
            };
        }
    }
}
