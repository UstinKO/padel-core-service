package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.KingOfCourtInstances;
import com.padle.core.application.conduct.live.PublicLiveData;
import com.padle.core.application.conduct.live.PublicLiveData.Event;
import com.padle.core.application.conduct.live.PublicLiveData.KingRound;
import com.padle.core.application.conduct.live.PublicLiveData.KingScoreboard;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.Format;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.State;
import com.padle.core.padelcoreservice.dto.americano.RankingCriteria;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Americano;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.King;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Metadata;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Pending;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Playoff;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Round;
import com.padle.core.padelcoreservice.dto.live.PublicLiveSnapshot;
import com.padle.core.padelcoreservice.exception.PublicLiveException;
import com.padle.core.padelcoreservice.mapper.PublicLiveMapper;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffReadService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PublicLiveService {
    private final PublicLiveAccess access;
    private final PublicLiveData data;
    private final KingOfCourtInstances kings;
    private final KingOfCourtService kingService;
    private final AmericanoService americano;
    private final TeamPlayoffService playoff;
    private final TeamPlayoffReadService playoffRead;
    private final PublicEventStateService states;
    private final PublicLiveMapper mapper;
    private final TournamentConductHistory conduct;
    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Timed(name = "public.live.time", tags = {"service=public-live", "operation=snapshot"})
    public PublicLiveSnapshot snapshot(long eventId) {
        return snapshot(access.readable(eventId));
    }

    @Timed(name = "public.live.time", tags = {"service=public-live", "operation=king-alias"})
    public PublicLiveSnapshot kingAlias(long kingId) {
        if (kingId < 1) {
            throw new PublicLiveException("LIVE_INVALID_ID");
        }
        long eventId = kings.tournamentId(kingId)
                .orElseThrow(() -> new PublicLiveException("LIVE_EVENT_NOT_FOUND"));
        var event = access.readable(eventId);
        if (kings.preferredRun(eventId).filter(current -> current.id().equals(kingId)).isEmpty()) {
            throw new PublicLiveException("LIVE_INSTANCE_CHANGED", absolute("/torneo/" + eventId + "/king-of-court"));
        }
        return snapshot(event);
    }

    private PublicLiveSnapshot snapshot(Event event) {
        var state = states.liveState(event);
        return switch (state.format()) {
            case KING_OF_COURT -> king(event, state);
            case AMERICANO -> americano(event, state);
            case TEAM_PLAYOFF -> playoff(event, state);
            case TEAM_PAIRS -> new Pending(metadata(event, state, null), state.format(), List.of());
            default -> throw new PublicLiveException("LIVE_FORMAT_UNSUPPORTED", absolute(eventPath(event, state)));
        };
    }

    private King king(Event event, State state) {
        var king = data.kingScoreboard(event.id());
        if (king.isEmpty()) {
            return new King(metadata(event, state, null), Format.KING_OF_COURT, null, null, List.of(), List.of());
        }
        var instance = king.orElseThrow();
        var rounds = instance.rounds().stream().map(round -> kingRound(instance, round)).toList();
        var ranking = kingService.getRanking(instance.id()).stream()
                .map(row -> mapper.kingRank(row, event.showLevels())).toList();
        return new King(metadata(event, state, instance.id()), Format.KING_OF_COURT, instance.currentRound(),
                instance.calibrationRounds(), rounds, ranking);
    }

    private Round kingRound(KingScoreboard instance, KingRound round) {
        String phase = round.roundNumber() <= instance.calibrationRounds() ? "CALIBRATION" : "MAIN";
        String status = round.completed() ? "COMPLETED" : "IN_PROGRESS";
        var courts = round.courts().stream().map(court -> mapper.kingCourt(court, phase, status)).toList();
        return new Round(round.id(), round.roundNumber(), phase, status, instance.maxCourts(), courts, List.of());
    }

    private Americano americano(Event event, State state) {
        long eventId = event.id();
        if (!data.hasAmericanoPlayers(eventId)) {
            return new Americano(metadata(event, state, null), Format.AMERICANO, null, List.of(), List.of());
        }
        var source = americano.getRankingWithDetails(eventId,
                RankingCriteria.builder().sortBy("score").ascending(false).build());
        var links = data.americanoMatchLinks(eventId);
        var rounds = americano.getRounds(eventId).stream().map(round -> mapper.round(round, links, "MAIN")).toList();
        var ranking = source.getRanking().stream().map(row -> mapper.americanoRank(row, event.showLevels())).toList();
        return new Americano(metadata(event, state, eventId), Format.AMERICANO,
                Optional.ofNullable(source.getFormatType()).map(Enum::name).orElse(""), rounds, ranking);
    }

    private Playoff playoff(Event event, State state) {
        long eventId = event.id();
        var ranking = playoff.getQualRanking(eventId).getRanking().stream()
                .map(row -> mapper.teamRank(row, event.showLevels())).toList();
        var qual = playoffRead.rounds(playoff.getQualRounds(eventId));
        playoffRead.qualificationOrdinals(eventId, qual);
        var knockout = playoffRead.rounds(playoff.getPlayoffRounds(eventId));
        var links = data.americanoMatchLinks(eventId);
        var rounds = Stream.concat(
                playoffRead.qualificationWaves(qual).stream().map(round -> mapper.round(round, links, "QUALIFICATION")),
                knockout.stream().map(round -> mapper.round(round, links, "PLAYOFF"))).toList();
        var queue = playoff.getQueue(eventId).stream().map(match -> mapper.match(match, links,
                match.getPlayoffStage() == null ? "QUALIFICATION" : "PLAYOFF")).toList();
        return new Playoff(metadata(event, state, eventId), Format.TEAM_PLAYOFF, rounds, ranking, queue);
    }

    private Metadata metadata(Event event, State state, Long instanceId) {
        long eventId = event.id();
        var topic = state.format() == Format.AMERICANO ? "" : "/topic/public/live/" + eventId;
        return new Metadata(eventId, event.name(), state.phase(), event.status().name(), instanceId,
                conduct.revision(eventId), Instant.now(), absolute(eventPath(event, state)), event.showLevels(), topic, 20);
    }

    private String eventPath(Event event, State state) {
        return state.livePath().isBlank() ? "/torneo/" + event.id() : state.livePath();
    }

    private String absolute(String path) {
        return baseUrl.replaceAll("/+$", "") + path;
    }
}
