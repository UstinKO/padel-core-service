package com.padle.core.web.player;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import org.springframework.security.core.Authentication;

import java.util.Optional;

public interface PlayerProfileReader {
    PlayerProfileResponse account(Authentication authentication);

    Optional<Profile> page(Authentication authentication);
}
