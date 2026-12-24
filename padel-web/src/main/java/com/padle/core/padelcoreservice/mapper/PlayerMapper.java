package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.identity.PlayerProfiles.NewPlayer;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;

@Mapper(componentModel = "spring")
public interface PlayerMapper {

    @Mapping(target = "oauth2User", constant = "false")
    @Mapping(target = "provider", ignore = true)
    @Mapping(target = "passwordChangedAt", ignore = true)
    NewPlayer toRegistration(RegistroRequestDto request, String passwordHash, LocalDateTime confirmedAt);

    PlayerResponseDto toResponse(Profile player);
}
