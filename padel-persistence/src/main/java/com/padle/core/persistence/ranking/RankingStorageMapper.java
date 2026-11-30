package com.padle.core.persistence.ranking;

import com.padle.core.application.ranking.ClassicRankings.Standing;
import com.padle.core.application.ranking.RankingStatistics;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RankingStorageMapper {
    @Mapping(target = "playerNombre", source = "player.nombre")
    @Mapping(target = "playerApellido", source = "player.apellido")
    @Mapping(target = "playerNombreCompleto", source = "player.nombreCompleto")
    @Mapping(target = "playerEmail", source = "player.email")
    @Mapping(target = "statistics", source = "ranking")
    Standing standing(Ranking ranking);

    RankingStatistics statistics(Ranking ranking);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "player", ignore = true)
    @Mapping(target = "posicionActual", ignore = true)
    @Mapping(target = "posicionAnterior", ignore = true)
    @Mapping(target = "mejorPosicion", ignore = true)
    @Mapping(target = "rachasActual", ignore = true)
    @Mapping(target = "rachasMaxima", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    @Mapping(target = "lastCalculatedAt", ignore = true)
    void apply(RankingStatistics statistics, @MappingTarget Ranking ranking);
}
