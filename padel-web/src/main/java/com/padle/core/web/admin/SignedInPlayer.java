package com.padle.core.web.admin;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import org.springframework.security.core.Authentication;

public interface SignedInPlayer {
    Profile player(Authentication authentication);
}
