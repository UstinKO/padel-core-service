package com.padle.core.web.registration;

import com.padle.core.web.registration.CanchaSiteBooking.Confirmed;
import com.padle.core.web.registration.CanchaSiteBooking.Review;
import com.padle.core.web.registration.CanchaSiteBooking.SavedPrice;
import com.padle.core.web.registration.CanchaSiteBooking.View;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public interface CanchaSiteBookingActions {
    View read(long eventId, @Nullable Object principal);
    Review review(long eventId, Object principal, String tariffCode);
    Confirmed confirm(long eventId, Object principal, UUID token);
    List<SavedPrice> ownPrices(Object principal);
    List<SavedPrice> organizerPrices(long eventId, @Nullable Object principal);

    final class RegistrationChanged extends RuntimeException {
        public RegistrationChanged(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
