package com.padle.core.persistence.conduct.kingofcourt;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Court;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Event;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Player;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Round;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Stats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Team;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface KingOfCourtConductMapper {

    @Mapping(target = "access", expression = "java(source.accessContext())")
    Event event(Tournament source);

    Player player(PlayerPadel source);

    Run run(TournamentKingOfCourt source);

    Team team(CourtTeam source);

    Stats stats(KingOfCourtPlayerStats source);

    @Mapping(target = "tournamentKing", ignore = true)
    @Mapping(target = "courts", ignore = true)
    Round round(KingOfCourtRound source);

    @Mapping(target = "round", ignore = true)
    @Mapping(target = "result", ignore = true)
    Court court(KingOfCourtCourt source);

    @Mapping(target = "round", ignore = true)
    @Mapping(target = "result", ignore = true)
    @Mapping(target = "players", ignore = true)
    @Mapping(target = "teams", ignore = true)
    Court courtPosition(KingOfCourtCourt source);

    @Mapping(target = "court", ignore = true)
    @Mapping(target = "winners", ignore = true)
    @Mapping(target = "losers", ignore = true)
    Result result(KingOfCourtMatchResult source);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tournament", ignore = true)
    @Mapping(target = "rounds", ignore = true)
    @Mapping(target = "playerStats", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    void updateRun(Run source, @MappingTarget TournamentKingOfCourt target);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tournamentKing", ignore = true)
    @Mapping(target = "courts", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    void updateRound(Round source, @MappingTarget KingOfCourtRound target);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tournamentKing", ignore = true)
    @Mapping(target = "player", ignore = true)
    void updateStats(Stats source, @MappingTarget KingOfCourtPlayerStats target);
}
