package com.padle.core.web.player;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/players/me/events")
@PreAuthorize("hasRole('PLAYER')")
public class PlayerEventsController {
    private final PlayerEventActions actions;

    public PlayerEventsController(PlayerEventActions actions) {
        this.actions = actions;
    }

    @PostMapping("/{registrationId}/withdraw")
    public ResponseEntity<Void> withdraw(@PathVariable long registrationId, @Valid @RequestBody Withdrawal input,
                                         Authentication authentication) {
        actions.withdraw(authentication, registrationId, input.version());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PutMapping("/{registrationId}/contact-visibility")
    public ResponseEntity<Void> visibility(@PathVariable long registrationId, @Valid @RequestBody ContactVisibility input,
                                           Authentication authentication) {
        actions.changeContactVisibility(authentication, registrationId, input.version(), input.shareContacts());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record Withdrawal(@NotNull @PositiveOrZero Long version) {}

    public record ContactVisibility(@NotNull @PositiveOrZero Long version, @NotNull Boolean shareContacts) {}
}
