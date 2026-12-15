package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentMatch;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentTeam;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Player;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.TeamSlot;
import com.padle.core.persistence.identity.PlayerPadel;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface TeamPlayoffReadMapper {
    Player player(PlayerPadel row);

    @Mapping(target = "tournamentId", source = "tournament.id")
    Round round(AmericanoRound row);

    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "plannedStart", source = "tournament.teamWaitingPlannedStart")
    @Mapping(target = "finishedAt", source = "tournament.teamWaitingFinishedAt")
    @Mapping(target = "tournamentStatus", source = "tournament.estado")
    Team team(AmericanoTeam row);

    @Mapping(target = "tournamentId", source = "row.tournament.id")
    @Mapping(target = "phase", source = "row.round.phase")
    @Mapping(target = "roundId", source = "row.round.id")
    Match match(AmericanoMatch row, TeamSlot team1, TeamSlot team2);

    @Mapping(target = "number", source = "teamNumber")
    @Mapping(target = "guestName", source = "player2Name")
    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "captainId", source = "player1.id")
    TeamSlot slot(AmericanoTeam row);

    OpponentTeam opponentTeam(AmericanoTeam row);

    @Mapping(target = "firstWinner", expression = "java(row.outcome().firstWinner())")
    OpponentMatch opponentMatch(AmericanoMatch row);
}
