package com.padle.core.padelcoreservice.mapper.americano;

import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerRankingDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.tournament.Nivel;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring", imports = {AmericanoPlayerStatus.class, Nivel.class})
public interface AmericanoMapper {

    // ── PlayerState → AmericanoPlayerDto ────────────────────────────────

    @Mapping(source = "player.id",       target = "playerId")
    @Mapping(source = "player.nombre",   target = "playerName")
    @Mapping(source = "player.apellido", target = "playerLastName")
    @Mapping(expression = "java(player.getPlayer().getNombreCompleto())",
            target = "playerFullName")
    @Mapping(source = "player.email",    target = "playerEmail")
    @Mapping(source = "player.telefono", target = "playerPhone")
    @Mapping(target = "pointDifference", expression = "java(player.getPointDifference())")
    @Mapping(target = "isActive",
            expression = "java(player.getStatus() == AmericanoPlayerStatus.ACTIVE)")
    @Mapping(target = "matchPoints", ignore = true)
    @Mapping(target = "additionalPoints", ignore = true)
    @Mapping(source = "player.playingSide", target = "playerPlayingSide")
    @Mapping(target = "tournamentId", ignore = true)
    AmericanoPlayerDto toDto(PlayerState player);

    List<AmericanoPlayerDto> toPlayerDtoList(List<PlayerState> players);

    // ── RoundState → AmericanoRoundDto ───────────────────────────────────

    // byePlayerNames вычисляется в сервисе — маппер не имеет доступа к списку всех игроков турнира
    @Mapping(target = "byePlayerNames", ignore = true)
    AmericanoRoundDto toDto(RoundState round);

    List<AmericanoRoundDto> toRoundDtoList(List<RoundState> rounds);

    // ── MatchState → AmericanoMatchDto ───────────────────────────────────

    @Mapping(source = "team1Player1.id",       target = "team1Player1Id")
    @Mapping(source = "team1Player1.nombre",   target = "team1Player1Name")
    @Mapping(source = "team1Player1.apellido", target = "team1Player1LastName")
    @Mapping(source = "team1Player2.id",       target = "team1Player2Id")
    @Mapping(source = "team1Player2.nombre",   target = "team1Player2Name")
    @Mapping(source = "team1Player2.apellido", target = "team1Player2LastName")

    @Mapping(source = "team2Player1.id",       target = "team2Player1Id")
    @Mapping(source = "team2Player1.nombre",   target = "team2Player1Name")
    @Mapping(source = "team2Player1.apellido", target = "team2Player1LastName")
    @Mapping(source = "team2Player2.id",       target = "team2Player2Id")
    @Mapping(source = "team2Player2.nombre",   target = "team2Player2Name")
    @Mapping(source = "team2Player2.apellido", target = "team2Player2LastName")

    @Mapping(expression = "java(match.getTeam1DisplayName())", target = "team1DisplayName")
    @Mapping(expression = "java(match.getTeam2DisplayName())", target = "team2DisplayName")
    @Mapping(target = "isCompleted",   expression = "java(match.isCompleted())")
    @Mapping(target = "isTeam1Winner", expression = "java(match.isTeam1Winner())")
    @Mapping(target = "pairingConfirmed", ignore = true)
    @Mapping(target = "team1Number", ignore = true)
    @Mapping(target = "team2Number", ignore = true)
    @Mapping(target = "team1MatchOrdinal", ignore = true)
    @Mapping(target = "team2MatchOrdinal", ignore = true)
    @Mapping(target = "queuePosition", ignore = true)
    @Mapping(target = "waitingMinutes", ignore = true)
    @Mapping(target = "team1WaitingSeconds", ignore = true)
    @Mapping(target = "team2WaitingSeconds", ignore = true)
    AmericanoMatchDto toDto(MatchState match);

    List<AmericanoMatchDto> toMatchDtoList(List<MatchState> matches);

    // ── PlayerState → AmericanoPlayerRankingDto ──────────────────────────

    @Mapping(source = "player.id",       target = "playerId")
    @Mapping(source = "player.nombre",   target = "playerName")
    @Mapping(source = "player.apellido", target = "playerLastName")
    @Mapping(target = "playerNivel", expression = "java(Nivel.orNullIfSinEspecificar(player.getPlayer().nivelJugador()))")
    @Mapping(target = "pointDifference", expression = "java(player.getPointDifference())")
    // position проставляется вручную в сервисе после сортировки
    @Mapping(target = "position", ignore = true)
    @Mapping(target = "matchPoints", ignore = true)
    @Mapping(target = "additionalPoints", ignore = true)
    @Mapping(source = "player.playingSide", target = "playerPlayingSide")
    AmericanoPlayerRankingDto toRankingDto(PlayerState player);
}
