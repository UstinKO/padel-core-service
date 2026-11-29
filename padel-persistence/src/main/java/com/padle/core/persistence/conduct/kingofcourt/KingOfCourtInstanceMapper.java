package com.padle.core.persistence.conduct.kingofcourt;

import com.padle.core.application.conduct.KingOfCourtInstances.Status;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface KingOfCourtInstanceMapper {
    @Mapping(target = "active", source = "isActive", defaultValue = "false")
    @Mapping(target = "finished", source = "isFinished", defaultValue = "false")
    Status toStatus(TournamentKingOfCourt source);
}
