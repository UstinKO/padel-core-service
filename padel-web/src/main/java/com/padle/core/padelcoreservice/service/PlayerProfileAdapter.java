package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.web.player.PlayerProfileReader;
import com.padle.core.web.player.PlayerProfileResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class PlayerProfileAdapter implements PlayerProfileReader {
    private final AccountService accounts;
    private final PlayerProfiles profiles;

    @Override
    public PlayerProfileResponse account(Authentication authentication) {
        return accounts.profile(authentication);
    }

    @Override
    public Optional<Profile> page(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof PlayerPrincipal player)) {
            return Optional.empty();
        }
        return Optional.of(profiles.findById(player.getId()).orElseThrow());
    }
}
