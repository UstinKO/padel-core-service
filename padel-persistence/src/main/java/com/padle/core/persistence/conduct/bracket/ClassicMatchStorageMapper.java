package com.padle.core.persistence.conduct.bracket;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches.NewMatch;
import com.padle.core.application.conduct.bracket.ClassicMatches.Result;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface ClassicMatchStorageMapper {

    ClassicMatchData toData(Match match);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "tournamentId", source = "tournamentId")
    @Mapping(target = "ronda", source = "ronda")
    @Mapping(target = "partidoNumero", source = "partidoNumero")
    @Mapping(target = "tipo", source = "tipo")
    @Mapping(target = "player1Id", source = "player1Id")
    @Mapping(target = "player2Id", source = "player2Id")
    Match newMatch(NewMatch source);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "set1Equipo1", source = "score.set1Equipo1")
    @Mapping(target = "set1Equipo2", source = "score.set1Equipo2")
    @Mapping(target = "set2Equipo1", source = "score.set2Equipo1")
    @Mapping(target = "set2Equipo2", source = "score.set2Equipo2")
    @Mapping(target = "set3Equipo1", source = "score.set3Equipo1")
    @Mapping(target = "set3Equipo2", source = "score.set3Equipo2")
    @Mapping(target = "superSetEquipo1", source = "score.superSetEquipo1")
    @Mapping(target = "superSetEquipo2", source = "score.superSetEquipo2")
    @Mapping(target = "ganadorId", source = "ganadorId")
    @Mapping(target = "perdedorId", source = "perdedorId")
    @Mapping(target = "puntosEquipo1", source = "puntosEquipo1")
    @Mapping(target = "puntosEquipo2", source = "puntosEquipo2")
    @Mapping(target = "estado", constant = "FINALIZADO")
    @Mapping(target = "fechaFin", source = "fechaFin")
    void applyResult(Result source, @MappingTarget Match match);
}
