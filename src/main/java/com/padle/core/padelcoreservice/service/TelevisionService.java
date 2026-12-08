package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.util.stream.Collectors;
import com.padle.core.padelcoreservice.dto.PublicEventResponse.Format;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Pending;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Playoff;
import com.padle.core.padelcoreservice.dto.live.PublicLiveSnapshot;
import com.padle.core.padelcoreservice.dto.live.TelevisionSnapshot;
import com.padle.core.padelcoreservice.exception.PublicLiveException;
import com.padle.core.padelcoreservice.mapper.TelevisionMapper;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffOpponentSources;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class TelevisionService {
    private final PublicLiveAccess access;
    private final PublicLiveService live;
    private final TeamPlayoffService playoffs;
    private final TeamPlayoffOpponentSources sources;
    private final TelevisionMapper mapper;
    private final AmericanoMatchRepository matches;
    private final TournamentRepository events;

    @Timed(name = "public.television.time", tags = {"operation=snapshot"})
    public TelevisionSnapshot snapshot(long eventId) {
        access.readable(eventId);
        var event = events.findById(eventId)
                .orElseThrow(() -> new PublicLiveException("LIVE_EVENT_NOT_FOUND"));
        var snapshot = live.snapshot(eventId);
        var data = confirmedQueue(eventId, playoff(snapshot));
        int courts = snapshot instanceof Pending ? 0 : playoffs.getConfiguredCourts(eventId);
        return mapper.snapshot(event, data, courts, sources.read(eventId));
    }

    private Playoff confirmedQueue(long eventId, Playoff source) {
        var confirmed = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(eventId).stream()
                .filter(match -> Boolean.TRUE.equals(match.getPairingConfirmed())
                        && match.getTeam1Id() != null && match.getTeam2Id() != null)
                .map(match -> match.getId()).collect(Collectors.toSet());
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
