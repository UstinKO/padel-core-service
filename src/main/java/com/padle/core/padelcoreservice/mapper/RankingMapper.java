package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.ranking.ClassicRankings.Standing;
import com.padle.core.padelcoreservice.dto.RankingDto;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.util.List;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RankingMapper {
    List<RankingDto> toDtos(List<Standing> standings);

    @Mapping(target = ".", source = "statistics")
    @Mapping(target = "playerId", ignore = true)
    RankingDto toDto(Standing standing);
}
