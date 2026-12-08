package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches.Score;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.ranking.ClassicMatchScore;
import com.padle.core.padelcoreservice.dto.BracketMatchDto;
import com.padle.core.padelcoreservice.dto.MatchDto;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.util.Objects;
import java.util.stream.Stream;

@Mapper(componentModel = "spring", imports = MatchStatus.class, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface MatchMapper {

    @Mapping(target = "resultadoString", expression = "java(formatResult(match))")
    @Mapping(target = "totalSetsJugados", expression = "java(countSets(match))")
    @Mapping(target = "isFinalizado", expression = "java(match.estado() == MatchStatus.FINALIZADO)")
    @Mapping(target = "isEnCurso", expression = "java(match.estado() == MatchStatus.EN_CURSO)")
    MatchDto toDto(ClassicMatchData match);

    @Mapping(target = "player3Id", ignore = true)
    @Mapping(target = "player4Id", ignore = true)
    @Mapping(target = "equipo1Nombre", ignore = true)
    @Mapping(target = "equipo2Nombre", ignore = true)
    @Mapping(target = "resultadoString", expression = "java(formatResult(match))")
    @Mapping(target = "isFinalizado", expression = "java(match.estado() == MatchStatus.FINALIZADO)")
    @Mapping(target = "isEnCurso", expression = "java(match.estado() == MatchStatus.EN_CURSO)")
    @Mapping(target = "isProgramado", expression = "java(match.estado() == MatchStatus.PROGRAMADO)")
    BracketMatchDto toBracketDto(ClassicMatchData match);

    Score toScore(MatchDto dto);

    ClassicMatchScore toRankingScore(ClassicMatchData match);

    default String formatResult(ClassicMatchData match) {
        return formatSet("", match.set1Equipo1(), match.set1Equipo2())
                + formatSet(", ", match.set2Equipo1(), match.set2Equipo2())
                + formatSet(", ", match.set3Equipo1(), match.set3Equipo2())
                + formatSet(", super: ", match.superSetEquipo1(), match.superSetEquipo2());
    }

    default int countSets(ClassicMatchData match) {
        return (int) Stream.of(match.set1Equipo1(), match.set2Equipo1(), match.set3Equipo1(), match.superSetEquipo1())
                .filter(Objects::nonNull).count();
    }

    private static String formatSet(String prefix, Integer first, Integer second) {
        return first == null || second == null ? "" : prefix + first + "-" + second;
    }
}
