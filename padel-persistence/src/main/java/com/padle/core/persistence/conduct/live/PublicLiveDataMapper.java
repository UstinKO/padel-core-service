package com.padle.core.persistence.conduct.live;

import com.padle.core.application.conduct.live.PublicLiveData.Event;
import com.padle.core.application.conduct.live.PublicLiveData.KingCourt;
import com.padle.core.application.conduct.live.PublicLiveData.KingPlayer;
import com.padle.core.application.conduct.live.PublicLiveData.KingResult;
import com.padle.core.application.conduct.live.PublicLiveData.KingRound;
import com.padle.core.application.conduct.live.PublicLiveData.KingScoreboard;
import com.padle.core.application.conduct.live.PublicLiveData.KingTeam;
import com.padle.core.application.conduct.live.PublicLiveData.MatchLinks;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.kingofcourt.CourtTeam;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourt;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtMatchResult;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRound;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR, imports = List.class)
public interface PublicLiveDataMapper {
    @Mapping(target = "name", source = "nombre")
    @Mapping(target = "type", source = "tipo")
    @Mapping(target = "modality", source = "modalidad")
    @Mapping(target = "status", source = "estado")
    @Mapping(target = "active", source = "isActive", defaultValue = "false")
    @Mapping(target = "showLevels", source = "mostrarNivel", defaultValue = "false")
    Event event(Tournament source);

    @Mapping(target = "rounds", source = "rounds")
    KingScoreboard kingScoreboard(TournamentKingOfCourt king, List<KingOfCourtRound> rounds);

    @Mapping(target = "completed", source = "isCompleted", defaultValue = "false")
    @Mapping(target = "courts", qualifiedByName = "orderedCourts")
    KingRound kingRound(KingOfCourtRound source);

    @Mapping(target = "players", qualifiedByName = "orderedPlayers")
    @Mapping(target = "teams", qualifiedByName = "orderedTeams")
    KingCourt kingCourt(KingOfCourtCourt source);

    @Mapping(target = "name", source = "nombreCompleto")
    KingPlayer kingPlayer(PlayerPadel source);

    @Mapping(target = "players", expression = "java(List.of(kingPlayer(source.getPlayer1()), kingPlayer(source.getPlayer2())))")
    KingTeam kingTeam(CourtTeam source);

    KingResult kingResult(KingOfCourtMatchResult source);

    @Mapping(target = "firstWinner", expression = "java(source.outcome().firstWinner())")
    MatchLinks matchLinks(AmericanoMatch source);

    default Optional<KingResult> optionalKingResult(KingOfCourtMatchResult source) {
        return Optional.ofNullable(source).map(this::kingResult);
    }

    @Named("orderedCourts")
    default List<KingCourt> orderedCourts(List<KingOfCourtCourt> source) {
        return source.stream().sorted(Comparator.comparing(KingOfCourtCourt::getCourtNumber))
                .map(this::kingCourt).toList();
    }

    @Named("orderedPlayers")
    default List<KingPlayer> orderedPlayers(List<PlayerPadel> source) {
        return source.stream().sorted(Comparator.comparing(PlayerPadel::getId)).map(this::kingPlayer).toList();
    }

    @Named("orderedTeams")
    default List<KingTeam> orderedTeams(List<CourtTeam> source) {
        return source.stream().sorted(Comparator.comparing(CourtTeam::getTeamNumber)).map(this::kingTeam).toList();
    }
}
