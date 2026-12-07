package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.PlayerSummaryDto;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface PlayerSummaryMapper {

    @Mapping(target = "guestAccount", expression = "java(player.isGuestAccount())")
    PlayerSummaryDto toSummary(Profile player);
}
