package com.padle.core.persistence.conduct.live;

import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.live.PublicLiveData;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoPlayerRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourtRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRoundRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPublicLiveData implements PublicLiveData {
    private final TournamentRepository events;
    private final AmericanoPlayerRepository players;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final TournamentKingOfCourtRepository kings;
    private final KingOfCourtCourtRepository courts;
    private final KingOfCourtRoundRepository kingRounds;
    private final PublicLiveDataMapper mapper;

    @Override
    public Optional<Event> event(long eventId) {
        return events.findById(eventId).map(mapper::event);
    }

    @Override
    public boolean hasAmericanoPlayers(long eventId) {
        return players.existsByTournamentId(eventId);
    }

    @Override
    public boolean hasRoundsInPhase(long eventId, TournamentPhase phase) {
        return rounds.existsByTournamentIdAndPhase(eventId, phase);
    }

    @Override
    public boolean hasRoundRobinRounds(long eventId) {
        return rounds.existsByTournamentIdAndPhaseIsNull(eventId);
    }

    @Override
    public Optional<KingScoreboard> kingScoreboard(long eventId) {
        return kings.findFirstByTournamentIdOrderByIsActiveDescIdDesc(eventId).map(this::kingScoreboard);
    }

    private KingScoreboard kingScoreboard(TournamentKingOfCourt king) {
        // Отдельные выборки заполняют коллекции кортов в одном контексте JPA без декартова произведения.
        courts.findPublicPlayers(king.getId());
        courts.findPublicTeams(king.getId());
        return mapper.kingScoreboard(king, kingRounds.findPublicRounds(king.getId()));
    }

    @Override
    public Map<Long, MatchLinks> americanoMatchLinks(long eventId) {
        return matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(eventId).stream()
                .collect(Collectors.toMap(AmericanoMatch::getId, mapper::matchLinks));
    }
}
