package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.persistence.identity.PlayerPadel;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface LegacyPlayerMapper {
    PlayerResponseDto toResponse(PlayerPadel player);
}
