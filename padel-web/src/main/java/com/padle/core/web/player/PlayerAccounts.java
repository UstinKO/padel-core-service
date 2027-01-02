package com.padle.core.web.player;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.web.player.PlayerProfileResponse;
import org.springframework.security.core.Authentication;

public interface PlayerAccounts {
    void changePassword(Authentication authentication, PlayerProfiles.PasswordChange request);

    void register(RegistroRequestDto request);

    PlayerProfileResponse update(Authentication authentication, PlayerProfiles.ProfileUpdate input);

    void updateLevel(Authentication authentication, Nivel nivel);
}
