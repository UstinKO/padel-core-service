package com.padle.core.padelcoreservice.controller.api;

import lombok.RequiredArgsConstructor;

import com.padle.core.padelcoreservice.telegram.TelegramPlayerAdapter;
import com.padle.core.padelcoreservice.service.AccountService;
import com.padle.core.padelcoreservice.telegram.*;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PlayerTelegramController {
    private final AccountService accounts;
    private final PlayerTelegramLinks links;
    private final PlayerTelegramStore store;

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/players/me/telegram")
    @PreAuthorize("hasRole('PLAYER')")
    public LinkStatus status(Authentication auth) {
        return links.status(TelegramPlayerAdapter.from(accounts.player(auth)));
    }

    @PostMapping("/players/me/telegram/link")
    @PreAuthorize("hasRole('PLAYER')")
    public Link link(Authentication auth, Locale locale) {
        return links.issue(TelegramPlayerAdapter.from(accounts.player(auth)), locale);
    }

    @PutMapping("/players/me/telegram/preference")
    @PreAuthorize("hasRole('PLAYER')")
    public LinkStatus preference(Authentication auth, @Valid @RequestBody PreferenceChange change) {
        return links.preference(TelegramPlayerAdapter.from(accounts.player(auth)), change.preference());
    }

    @PutMapping("/players/me/telegram/invitation")
    @PreAuthorize("hasRole('PLAYER')")
    public LinkStatus invitation(Authentication auth, @Valid @RequestBody InvitationChange change) {
        return links.invitation(TelegramPlayerAdapter.from(accounts.player(auth)), change.dismissed());
    }

    @DeleteMapping("/players/me/telegram")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PLAYER')")
    public void disconnect(Authentication auth) {
        store.disconnect(accounts.player(auth).id());
    }

}
