package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerAccountRules;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.AccountMapper;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.web.admin.SignedInPlayer;
import com.padle.core.web.player.PlayerAccounts;
import com.padle.core.web.player.PlayerProfileResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccountService implements SignedInPlayer, PlayerAccounts {
    private final PlayerProfiles profiles;
    private final PlayerRegistrationService registration;
    private final PlayerAccountRules rules;
    private final AccountMapper mapper;

    public PlayerProfileResponse profile(Authentication authentication) {
        return mapper.profile(player(authentication));
    }

    public Profile player(Authentication authentication) {
        return profiles.findById(authenticatedPlayerId(authentication))
                .filter(Profile::activo)
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
    }

    static Long authenticatedPlayerId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated())
            throw new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
        if (!(authentication.getPrincipal() instanceof PlayerPrincipal player))
            throw new AccountException(HttpStatus.FORBIDDEN, "PLAYER_REQUIRED");
        return player.getId();
    }

    @Transactional
    public void register(RegistroRequestDto request) {
        var signup = rules.prepareSignup(new PlayerAccountRules.Signup(request.getNombre(), request.getApellido(),
                request.getEmail(), request.getTelefono(), request.getTelegramUsername()), request.getPassword(), request.getConfirmPassword());
        request.setNombre(signup.nombre());
        request.setApellido(signup.apellido());
        request.setEmail(signup.email());
        request.setTelefono(signup.telefono());
        request.setTelegramUsername(signup.telegramUsername());
        registration.register(request);
    }

    @Transactional
    public PlayerProfileResponse update(Authentication authentication, PlayerProfiles.ProfileUpdate input) {
        return mapper.profile(rules.update(player(authentication), input));
    }

    @Transactional
    public void updateLevel(Authentication authentication, Nivel level) {
        rules.updateLevel(player(authentication), level);
    }

    @Transactional
    public void changePassword(Authentication authentication, PlayerProfiles.PasswordChange request) {
        rules.changePassword(authenticatedPlayerId(authentication), request);
    }
}
