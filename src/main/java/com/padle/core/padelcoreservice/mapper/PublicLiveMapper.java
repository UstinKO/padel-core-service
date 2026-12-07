package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.conduct.live.PublicLiveData.KingCourt;
import com.padle.core.application.conduct.live.PublicLiveData.KingPlayer;
import com.padle.core.application.conduct.live.PublicLiveData.MatchLinks;
import com.padle.core.padelcoreservice.dto.PlayerStatsDTO;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerRankingDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.AmericanoRank;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.KingRank;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Match;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Participant;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Round;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Side;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.TeamRank;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.Collectors;

@Mapper(componentModel = "spring", imports = Participant.class)
public interface PublicLiveMapper {
    MatchLinks NO_MATCH_LINKS = new MatchLinks(null, null, null);

    @Mapping(target="playerNivel", expression="java(showLevels ? source.getPlayerNivel() : null)")
    @Mapping(target="playingSide", expression="java(showLevels ? source.getPlayerPlayingSide() : null)")
    KingRank kingRank(PlayerStatsDTO source, @Context boolean showLevels);

    @Mapping(target="playerName", expression="java(name(source.getPlayerName(),source.getPlayerLastName()))")
    @Mapping(target="playerNivel", expression="java(showLevels ? source.getPlayerNivel() : null)")
    @Mapping(target="playingSide", expression="java(showLevels ? source.getPlayerPlayingSide() : null)")
    AmericanoRank americanoRank(AmericanoPlayerRankingDto source, @Context boolean showLevels);

    @Mapping(target="player1", expression="java(new Participant(source.getPlayer1Id(), source.getPlayer1Name(), showLevels ? source.getPlayer1Nivel() : null, showLevels ? source.getPlayer1PlayingSide() : null))")
    @Mapping(target="player2", expression="java(new Participant(source.getPlayer2Id(), source.getPlayer2Name(), showLevels ? source.getPlayer2Nivel() : null, showLevels ? source.getPlayer2PlayingSide() : null))")
    TeamRank teamRank(AmericanoTeamDto source, @Context boolean showLevels);

    @Mapping(target="playingSide", ignore=true)
    @Mapping(target="level", ignore=true)
    Participant participant(KingPlayer source);

    default String name(String first, String last) {
        return Stream.of(first,last).filter(Objects::nonNull).filter(value -> !value.isBlank()).collect(Collectors.joining(" "));
    }

    default List<Participant> people(Long firstId, String first, String firstLast, Long secondId, String second, String secondLast) {
        return Stream.of(person(firstId, name(first,firstLast)), person(secondId,name(second,secondLast)))
                .flatMap(Optional::stream).toList();
    }

    default Optional<Participant> person(Long id, String name) {
        return id == null && name.isBlank() ? Optional.empty() : Optional.of(new Participant(id,name,null));
    }

    default Match match(AmericanoMatchDto source, Map<Long, MatchLinks> matchLinks, String phase) {
        var first = new Side(source.getTeam1Id(), source.getTeam1Number(), source.getTeam1DisplayName(),
                people(source.getTeam1Player1Id(),source.getTeam1Player1Name(),source.getTeam1Player1LastName(),
                        source.getTeam1Player2Id(),source.getTeam1Player2Name(),source.getTeam1Player2LastName()),
                source.getTeam1Score(), source.getTeam1Games(), source.getTeam1MatchOrdinal());
        var second = new Side(source.getTeam2Id(), source.getTeam2Number(), source.getTeam2DisplayName(),
                people(source.getTeam2Player1Id(),source.getTeam2Player1Name(),source.getTeam2Player1LastName(),
                        source.getTeam2Player2Id(),source.getTeam2Player2Name(),source.getTeam2Player2LastName()),
                source.getTeam2Score(), source.getTeam2Games(), source.getTeam2MatchOrdinal());
        var links = matchLinks.getOrDefault(source.getId(), NO_MATCH_LINKS);
        return new Match(source.getId(),source.getMatchNumber(),source.getCourtNumber(),phase,source.getPlayoffStage(),
                source.getStatus().name(), first, second, Boolean.TRUE.equals(source.getIsCompleted()), links.firstWinner(),
                links.nextMatchId(), links.nextMatchSlot(),
                Boolean.TRUE.equals(source.getPriority()), source.getQueuePosition(),source.getWaitingMinutes());
    }

    default Round round(AmericanoRoundDto source, Map<Long, MatchLinks> matchLinks, String phase) {
        return new Round(source.getId(),source.getRoundNumber(),phase,source.getStatus().name(),source.getCourts(),
                source.getMatches().stream().map(value -> match(value, matchLinks, phase)).toList(),
                Objects.requireNonNullElse(source.getByePlayerNames(),List.of()));
    }

    default Match kingCourt(KingCourt source, String phase, String status) {
        var result = source.result();
        var sides = source.teams().stream().map(team -> kingSide(team.teamNumber(), team.players(), null)).toList();
        var first = sides.isEmpty() ? kingSide(null, source.players(), null) : sides.get(0);
        var second = sides.size() > 1 ? sides.get(1) : kingSide(null, List.of(), null);
        var winningIds = result.map(data -> data.winners().stream().map(KingPlayer::id).toList()).orElse(List.of());
        if (result.isPresent() && sides.size() < 2) {
            var data = result.orElseThrow();
            first = kingSide(null, data.winners(), data.winnersScore());
            second = kingSide(null, data.losers(), data.losersScore());
        } else if (result.isPresent()) {
            var data = result.orElseThrow();
            boolean firstWon = first.players().stream().anyMatch(player -> winningIds.contains(player.id()));
            first = new Side(null, first.number(), "", first.players(),
                    firstWon ? data.winnersScore() : data.losersScore(), null, null);
            second = new Side(null, second.number(), "", second.players(),
                    firstWon ? data.losersScore() : data.winnersScore(), null, null);
        }
        boolean firstWon = first.players().stream().anyMatch(player -> winningIds.contains(player.id()));
        return new Match(source.id(), source.courtNumber(), source.courtNumber(), phase, null,
                result.isPresent() ? "COMPLETED" : status, first, second, result.isPresent(),
                result.isPresent() ? firstWon : null, null, null, false, null, null);
    }

    private Side kingSide(Integer number, List<KingPlayer> players, Integer score) {
        return new Side(null, number, "", players.stream().map(this::participant).toList(), score, null, null);
    }
}
