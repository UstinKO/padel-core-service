package com.padle.core.web.registration;

import com.padle.core.web.registration.CanchaSiteBooking.Confirmation;
import com.padle.core.web.registration.CanchaSiteBooking.Confirmed;
import com.padle.core.web.registration.CanchaSiteBooking.Review;
import com.padle.core.web.registration.CanchaSiteBooking.SavedPrice;
import com.padle.core.web.registration.CanchaSiteBooking.Selection;
import com.padle.core.web.registration.CanchaSiteBooking.View;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class CanchaSiteBookingController {
    private final CanchaSiteBookingActions booking;

    public CanchaSiteBookingController(CanchaSiteBookingActions booking) {
        this.booking = booking;
    }

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/api/tournaments/{eventId}/booking-prices")
    public View prices(@PathVariable long eventId, @AuthenticationPrincipal Object principal) {
        return booking.read(eventId, principal);
    }

    @PostMapping("/players/tournaments/{eventId}/booking-review")
    @PreAuthorize("hasRole('PLAYER')")
    public Review review(@PathVariable long eventId, @Valid @RequestBody Selection selection,
                         @AuthenticationPrincipal Object principal) {
        return booking.review(eventId, principal, selection.tariffCode());
    }

    @PostMapping("/players/tournaments/{eventId}/booking-confirm")
    @PreAuthorize("hasRole('PLAYER')")
    public Confirmed confirm(@PathVariable long eventId, @Valid @RequestBody Confirmation confirmation,
                             @AuthenticationPrincipal Object principal) {
        return booking.confirm(eventId, principal, confirmation.token());
    }

    @GetMapping("/players/booking-prices")
    @PreAuthorize("hasRole('PLAYER')")
    public List<SavedPrice> ownPrices(@AuthenticationPrincipal Object principal) {
        return booking.ownPrices(principal);
    }

    @GetMapping("/api/admin/tournaments/{eventId}/booking-prices")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER','OWNER','CLUB_ADMIN')")
    public List<SavedPrice> organizerPrices(@PathVariable long eventId, @AuthenticationPrincipal Object principal) {
        return booking.organizerPrices(eventId, principal);
    }
}
