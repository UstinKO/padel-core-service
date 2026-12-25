package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ConnectionStatistics;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Summary;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels;
import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AdminTelegramController {
    private final AdminTelegramActions actions;
    private final PlayerTelegramBookingStatistics bookingStatistics;
    private final PlayerTelegramBookingJourney bookingJourney;

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/admin/telegram/connections")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ConnectionStatistics connections() {
        return actions.connections();
    }

    @GetMapping("/admin/telegram/bookings/statistics")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public PlayerTelegramBookingStatistics.Statistics bookingStatistics() {
        return bookingStatistics.statistics(Instant.now());
    }

    @GetMapping("/admin/telegram/bookings/journey")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public PlayerTelegramBookingJourney.Statistics bookingJourney() {
        return bookingJourney.journey(Instant.now());
    }

    @GetMapping("/admin/tournaments/{id}/telegram")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public Summary overview(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        return actions.overview(id, owner);
    }

    @PostMapping("/admin/tournaments/{id}/telegram/confirmations")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public Summary request(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        return actions.request(id, owner);
    }

    @PostMapping("/admin/tournaments/{id}/telegram/confirmations/preview")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public TelegramConfirmationModels.Preview previewConfirmations(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        return actions.preview(id, owner);
    }

    @PostMapping("/admin/tournaments/{id}/telegram/confirmations/send")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public Summary sendConfirmations(@PathVariable long id, @AuthenticationPrincipal Owner owner,
                                     @Valid @RequestBody TelegramConfirmationModels.Send command) {
        return actions.send(id, owner, command);
    }

    @PostMapping("/admin/telegram/summary")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void summary(@AuthenticationPrincipal Owner owner) {
        actions.summary(owner);
    }
}
