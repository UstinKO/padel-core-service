package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffOpponentSources;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.web.event.PublicEventResponse.Format;
import com.padle.core.web.live.PublicLive;
import com.padle.core.web.live.PublicLiveDtos.Pending;
import com.padle.core.web.live.PublicLiveDtos.Playoff;
import com.padle.core.web.live.PublicLiveException;
import com.padle.core.web.live.PublicLiveReadAccess;
import com.padle.core.web.live.PublicLiveSnapshot;
import com.padle.core.web.live.Television;
import com.padle.core.web.live.TelevisionMapper;
import com.padle.core.web.live.TelevisionSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class TelevisionService implements Television {
    private final PublicLiveReadAccess access;
    private final PublicLive live;
    private final TeamPlayoffService playoffs;
    private final TeamPlayoffOpponentSources sources;
    private final TelevisionMapper mapper;
    private final TeamPlayoffReads matches;
    private final TournamentCardStore events;

    @Override
    @Timed(name = "public.television.time", tags = {"operation=snapshot"})
    public TelevisionSnapshot snapshot(long eventId) {
        access.readable(eventId);
        var event = events.find(eventId)
                .orElseThrow(() -> new PublicLiveException("LIVE_EVENT_NOT_FOUND"));
        var snapshot = live.snapshot(eventId);
        var data = confirmedQueue(eventId, playoff(snapshot));
        int courts = snapshot instanceof Pending ? 0 : playoffs.getConfiguredCourts(eventId);
        return mapper.snapshot(event, data, courts, sources.read(eventId));
    }

    private Playoff confirmedQueue(long eventId, Playoff source) {
        var confirmed = matches.matches(eventId).stream()
                .filter(match -> Boolean.TRUE.equals(match.getPairingConfirmed())
                        && match.getTeam1Id() != null && match.getTeam2Id() != null)
                .map(TeamPlayoffReads.Match::getId).collect(Collectors.toSet());
        return new Playoff(source.metadata(), source.format(), source.rounds(), source.ranking(),
                source.queue().stream().filter(match -> confirmed.contains(match.id())).toList());
    }

    private Playoff playoff(PublicLiveSnapshot snapshot) {
        if (snapshot instanceof Playoff playoff) {
            return playoff;
        }
        if (snapshot instanceof Pending pending && pending.format() == Format.TEAM_PAIRS) {
            return new Playoff(pending.metadata(), Format.TEAM_PLAYOFF, List.of(), List.of(), List.of());
        }
        throw new PublicLiveException("LIVE_FORMAT_UNSUPPORTED", snapshot.metadata().canonicalUrl());
    }
}
