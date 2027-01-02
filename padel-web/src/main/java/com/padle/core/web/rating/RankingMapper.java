package com.padle.core.web.rating;

import com.padle.core.application.ranking.ClassicRankings.Standing;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RankingMapper {
    List<RankingDto> toDtos(List<Standing> standings);

    @Mapping(target = ".", source = "statistics")
    @Mapping(target = "playerId", ignore = true)
    RankingDto toDto(Standing standing);
}
