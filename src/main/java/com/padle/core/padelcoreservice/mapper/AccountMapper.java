package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.dto.AccountDtos;
import com.padle.core.web.player.PlayerProfileResponse;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface AccountMapper {
    PlayerProfileResponse profile(PlayerProfiles.Profile player);

    PlayerProfiles.ProfileUpdate profileUpdate(AccountDtos.ProfileUpdate request);

    PlayerProfiles.PasswordChange passwordChange(AccountDtos.PasswordChange request);
}
