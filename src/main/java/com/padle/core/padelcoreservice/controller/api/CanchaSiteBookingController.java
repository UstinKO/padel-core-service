package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Confirmation;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Confirmed;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Review;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.SavedPrice;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Selection;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.View;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.service.CanchaSiteBookingService;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class CanchaSiteBookingController {
    private final CanchaSiteBookingService booking;

    @ModelAttribute
    public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/api/tournaments/{eventId}/booking-prices")
    public View prices(@PathVariable long eventId, @AuthenticationPrincipal Object principal) {
        return booking.read(eventId, SecurityUtils.playerPrincipal(principal).map(PlayerPrincipal::getId).orElse(0L));
    }

    @PostMapping("/players/tournaments/{eventId}/booking-review")
    @PreAuthorize("hasRole('PLAYER')")
    public Review review(@PathVariable long eventId, @Valid @RequestBody Selection selection,
                         @AuthenticationPrincipal PlayerPrincipal player) {
        return booking.review(eventId, player.getId(), selection.tariffCode());
    }

    @PostMapping("/players/tournaments/{eventId}/booking-confirm")
    @PreAuthorize("hasRole('PLAYER')")
    public Confirmed confirm(@PathVariable long eventId, @Valid @RequestBody Confirmation confirmation,
                             @AuthenticationPrincipal PlayerPrincipal player) {
        return booking.confirm(eventId, player.getId(), confirmation.token());
    }

    @GetMapping("/players/booking-prices")
    @PreAuthorize("hasRole('PLAYER')")
    public List<SavedPrice> ownPrices(@AuthenticationPrincipal PlayerPrincipal player) {
        return booking.ownPrices(player.getId());
    }

    @GetMapping("/api/admin/tournaments/{eventId}/booking-prices")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER','OWNER','CLUB_ADMIN')")
    public List<SavedPrice> organizerPrices(@PathVariable long eventId, @AuthenticationPrincipal Owner owner) {
        return booking.organizerPrices(eventId, owner);
    }
}
