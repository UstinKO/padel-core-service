package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.telegram.TelegramAudienceData.Player;
import com.padle.core.application.telegram.TelegramAudienceModels.*;
import java.util.Set;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface TelegramAudienceMapper extends com.padle.core.application.telegram.TelegramMessagePreviewService.CandidateMapper {
    @Mapping(target = "playerId", source = "player.id")
    @Mapping(target = "language", source = "player.locale.language")
    Candidate candidate(Player player, Set<Group> groups, Availability availability);
}
