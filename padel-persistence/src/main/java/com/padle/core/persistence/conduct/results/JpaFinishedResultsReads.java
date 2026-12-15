package com.padle.core.persistence.conduct.results;

import com.padle.core.application.conduct.results.FinishedResults.Match;
import com.padle.core.application.conduct.results.FinishedResultsReads;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourt;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourtRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaFinishedResultsReads implements FinishedResultsReads {
    private final TournamentKingOfCourtRepository kings;
    private final KingOfCourtCourtRepository courts;
    private final AmericanoMatchRepository matches;
    private final AmericanoTeamRepository teams;
    private final FinishedResultsReadMapper mapper;

    @Override
    public List<Match> kingRows(long tournamentId) {
        return kings.findFirstByTournamentIdOrderByIsActiveDescIdDesc(tournamentId)
                .map(TournamentKingOfCourt::getId).map(courts::findPublicPlayers).orElseGet(List::of)
                .stream().filter(court -> court.getResult() != null)
                .sorted(Comparator.comparing((KingOfCourtCourt court) -> court.getRound().getRoundNumber())
                        .thenComparing(KingOfCourtCourt::getCourtNumber))
                .map(mapper::king).toList();
    }

    @Override
    public AmericanoRows americanoRows(long tournamentId) {
        var all = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId);
        if (all.isEmpty()) {
            return new AmericanoRows(false, List.of(), List.of());
        }
        boolean playoff = all.stream().anyMatch(match -> match.getPlayoffStage() != null);
        var teamList = teams.findByTournamentId(tournamentId);
        var teamNames = teamList.stream().collect(Collectors.toMap(AmericanoTeam::getId, AmericanoTeam::getDisplayName));
        var rows = all.stream().filter(match -> !playoff || match.getPlayoffStage() != null)
                .map(match -> mapper.americano(match, playoff, teamNames)).toList();
        return new AmericanoRows(playoff, teamList.stream().map(mapper::team).toList(), rows);
    }
}
