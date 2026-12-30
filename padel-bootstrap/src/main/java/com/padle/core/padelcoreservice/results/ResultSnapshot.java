package com.padle.core.padelcoreservice.results;

import com.padle.core.application.results.ResultExport;
import com.padle.core.application.results.ResultReport;
import com.padle.core.application.results.ResultReportBuilder;
import com.padle.core.application.results.ResultExportSource;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.padelcoreservice.dto.americano.RankingCriteria;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.stream.Collectors;

import com.padle.core.application.results.ResultReport.Standing;

@Service
@RequiredArgsConstructor
public class ResultSnapshot implements ResultReport.Reader, ResultReportBuilder.Rankings {
    private final ResultExportSource source;
    private final KingOfCourtService kingService;
    private final AmericanoService americano;
    private final TeamAmericanoService circle;
    private final ResultStandingsMapper mapper;

    @Override
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ, timeout=30)
    @Timed("admin.results.export.snapshot.time")
    public ResultReport read(long id, boolean contacts) {
        try {
            var data = source.find(id, contacts).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
            return new ResultReportBuilder(this).build(data, contacts);
        } catch (ResourceNotFoundException missing) {
            throw new ResultExport.NotFound(missing);
        }
    }

    @Override
    public Map<Long, Standing> king(long runId) {
        return kingService.getRanking(runId).stream()
                .collect(Collectors.toMap(row -> row.getPlayerId(), mapper::king));
    }

    @Override
    public boolean americanoInitialized(long eventId) {
        return americano.isInitialized(eventId);
    }

    @Override
    public Map<Long, Standing> americano(long eventId, AmericanoFinalOrder order) {
        var criteria = new RankingCriteria(order.sortBy(), order.ascending());
        return americano.getRankingWithDetails(eventId, criteria).getRanking().stream()
                .collect(Collectors.toMap(row -> row.getPlayerId(), mapper::americano));
    }

    @Override
    public Map<Long, Standing> circleTeams(long id) {
        var ranking=circle.getRanking(id);
        var places=ranking.getFinalRanking().stream().collect(Collectors.toMap(row->row.teamId(),row->row.position()));
        return ranking.getRanking().stream().collect(Collectors.toMap(row->row.getId(),row->new Standing(
                places.get(row.getId()),row.getMatchesPlayed(),row.getMatchesWon(),row.getMatchesLost(),row.getMatchesDrawn(),
                Long.valueOf(row.getPointsScored()),null,null,Long.valueOf(row.getTotalScore()),ranking.getScoringMode().name().equals("SETS")?"GAMES":"POINTS",null)));
    }
}
