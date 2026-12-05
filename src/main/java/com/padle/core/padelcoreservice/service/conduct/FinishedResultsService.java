package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.engines.results.FinishedPlayoff;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.*;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.mapper.conduct.FinishedResultsMapper;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.persistence.conduct.americano.*;
import com.padle.core.persistence.conduct.kingofcourt.*;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FinishedResultsService {
    private final FinishedResultsMapper mapper;
    private final TournamentRepository tournaments;
    private final TournamentAccessService access;
    private final TournamentConductHistory history;
    private final AmericanoMatchRepository matches;
    private final AmericanoTeamRepository teams;
    private final AmericanoRoundRepository rounds;
    private final TournamentKingOfCourtRepository kings;
    private final KingOfCourtCourtRepository courts;
    private final KingOfCourtService kingService;
    private final AmericanoService americano;
    private final TeamAmericanoService circle;
    private final WebSocketService webSocket;

    public Editor editor(Long tournamentId, Owner owner) {
        var tournament = requireFinished(tournamentId, owner);
        long version = history.revision(tournamentId);
        var editor = read(tournament, version);
        if (version != history.revision(tournamentId)) fail("conduct.history.stale");
        return editor;
    }

    @Transactional
    @ConductChange(ConductAction.FINISHED_RESULTS)
    public void save(Long tournamentId, Correction correction, Owner owner) {
        var tournament = requireFinished(tournamentId, owner);
        if (!correction.confirmed() || correction.matches() == null || correction.matches().size() > 5000) {
            fail("finished.results.confirm");
        }
        var editor = read(tournament, correction.expectedVersion());
        validateIds(editor, correction);
        if (editor.format() == Format.PLAYOFF) savePlayoff(tournament, correction);
        else if (editor.format() == Format.KING) saveKing(editor, correction, owner);
        else saveAmericano(tournamentId, editor, correction, owner);
        if (tournament.getEstado() != TournamentStatus.FINALIZADO) fail("finished.results.unavailable");
    }

    private Tournament requireFinished(long id, Owner owner) {
        var tournament = tournaments.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        access.assertCanManage(owner, tournament.accessContext());
        if (tournament.getEstado() != TournamentStatus.FINALIZADO
                || !List.of(TournamentType.KING_OF_COURT, TournamentType.AMERICANO, TournamentType.AMERICANO_TEAMS)
                .contains(tournament.getTipo())) fail("finished.results.unavailable");
        return tournament;
    }

    private Editor read(Tournament tournament, long version) {
        if (tournament.getTipo() == TournamentType.KING_OF_COURT) {
            var king = kings.findFirstByTournamentIdOrderByIsActiveDescIdDesc(tournament.getId())
                    .orElseThrow(() -> new InvalidStateException("finished.results.empty"));
            var rows = courts.findPublicPlayers(king.getId()).stream().filter(court -> court.getResult() != null)
                    .sorted(Comparator.comparing((KingOfCourtCourt c) -> c.getRound().getRoundNumber())
                            .thenComparing(KingOfCourtCourt::getCourtNumber))
                    .map(mapper::king).toList();
            if (rows.isEmpty()) fail("finished.results.empty");
            return new Editor(version, Format.KING, List.of(), rows);
        }
        var all = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournament.getId());
        boolean playoff = all.stream().anyMatch(m -> m.getPlayoffStage() != null);
        var selected = all.stream().filter(m -> !playoff || m.getPlayoffStage() != null).toList();
        if (selected.isEmpty()) fail("finished.results.empty");
        var teamList = teams.findByTournamentId(tournament.getId());
        var teamNames = teamList.stream().collect(Collectors.toMap(AmericanoTeam::getId, AmericanoTeam::getDisplayName));
        var rows = selected.stream().map(match -> mapper.americano(match, playoff, teamNames)).toList();
        Format format = playoff ? Format.PLAYOFF
                : tournament.getTipo() == TournamentType.AMERICANO ? Format.AMERICANO : Format.ROUND_ROBIN;
        return new Editor(version, format,
                teamList.stream().map(mapper::team).toList(), rows);
    }

    private void validateIds(Editor editor, Correction correction) {
        var submitted = correction.matches().stream().map(Change::id).collect(Collectors.toSet());
        var expected = editor.matches().stream().map(Match::id).collect(Collectors.toSet());
        if (submitted.size() != correction.matches().size() || !submitted.equals(expected)) fail("finished.results.matches");
    }

    private void saveKing(Editor editor, Correction correction, Owner owner) {
        var existing = editor.matches().stream().collect(Collectors.toMap(Match::id, Function.identity()));
        for (var change : correction.matches()) {
            var old = existing.get(change.id());
            validateFixedTeams(old, change);
            if (!validScore(change) || change.firstScore() <= change.secondScore()) fail("finished.results.score");
            if (!sameScores(old, change)) kingService.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
        }
    }

    private void saveAmericano(long tournamentId, Editor editor, Correction correction, Owner owner) {
        var existing = editor.matches().stream().collect(Collectors.toMap(Match::id, Function.identity()));
        for (var change : correction.matches()) {
            var old = existing.get(change.id());
            validateFixedTeams(old, change);
            if (sameScores(old, change)) continue;
            if (!validScore(change)) fail("finished.results.score");
            var match = matches.findById(change.id()).orElseThrow();
            var completedAt = match.getCompletedAt();
            if (editor.format() == Format.ROUND_ROBIN) circle.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
            else americano.correctFinishedScore(new AmericanoMatchResultDto(change.id(), change.firstScore(), change.secondScore()), owner);
            if (completedAt != null) match.setCompletedAt(completedAt);
        }
        if (editor.format() == Format.ROUND_ROBIN) circle.updateTeamPositions(tournamentId);
    }

    private void savePlayoff(Tournament tournament, Correction correction) {
        var stored = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournament.getId()).stream()
                .filter(m -> m.getPlayoffStage() != null).collect(Collectors.toMap(AmericanoMatch::getId, Function.identity()));
        var teamMap = teams.findByTournamentId(tournament.getId()).stream()
                .collect(Collectors.toMap(AmericanoTeam::getId, Function.identity()));
        var bracket = correction.matches().stream().map(change -> {
            if (!validScore(change) || change.firstTeamId() == null || change.secondTeamId() == null) fail("finished.results.score");
            return new FinishedPlayoff.Match(change.id(), stored.get(change.id()).getPlayoffStage().ordinal(),
                    change.firstTeamId(), change.secondTeamId(), change.firstScore(), change.secondScore());
        }).toList();
        FinishedPlayoff.Places places;
        try {
            places = FinishedPlayoff.validate(bracket, teamMap.values().stream()
                    .filter(team -> team.getStatus() != AmericanoPlayerStatus.NO_SHOW)
                    .map(AmericanoTeam::getId).collect(Collectors.toSet()));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidStateException("finished.results.invalid_bracket");
        }
        correction.matches().forEach(change -> replacePlayoff(stored.get(change.id()), change, teamMap));
        matches.saveAll(stored.values());
        stored.values().stream().map(AmericanoMatch::getRound).distinct().forEach(round -> {
            round.setStatus(AmericanoRoundStatus.COMPLETED);
            rounds.save(round);
        });
        teamMap.values().forEach(team -> team.setCurrentPosition(null));
        teamMap.get(places.champion()).setCurrentPosition(1);
        teamMap.get(places.runnerUp()).setCurrentPosition(2);
        teams.saveAll(teamMap.values());
        AfterCommit.run(() -> webSocket.notifyTeamPlayoffStateUpdated(tournament.getId()));
    }

    private void replacePlayoff(AmericanoMatch match, Change change, Map<Long, AmericanoTeam> teamMap) {
        var first = teamMap.get(change.firstTeamId());
        var second = teamMap.get(change.secondTeamId());
        match.setTeam1Id(first.getId());
        match.setTeam2Id(second.getId());
        match.setTeam1Player1(first.getPlayer1());
        match.setTeam1Player2(first.getPlayer2());
        match.setTeam2Player1(second.getPlayer1());
        match.setTeam2Player2(second.getPlayer2());
        match.setTeam1Games(change.firstScore());
        match.setTeam2Games(change.secondScore());
        match.setTeam1Score(change.firstScore() > change.secondScore() ? 1 : 0);
        match.setTeam2Score(change.secondScore() > change.firstScore() ? 1 : 0);
        match.setStatus(AmericanoRoundStatus.COMPLETED);
        match.setPlayoffPairChanged(true);
        match.setPairingConfirmed(true);
        match.setNextMatchId(null);
        match.setNextMatchSlot(null);
        match.setNote(first.getDisplayName() + " vs " + second.getDisplayName());
    }

    private void validateFixedTeams(Match old, Change change) {
        if (!Objects.equals(old.firstTeamId(), change.firstTeamId()) || !Objects.equals(old.secondTeamId(), change.secondTeamId())) {
            fail("finished.results.matches");
        }
    }
    private boolean validScore(Change change) {
        return change.firstScore() != null && change.secondScore() != null
                && change.firstScore() >= 0 && change.secondScore() >= 0
                && change.firstScore() <= 1000 && change.secondScore() <= 1000;
    }
    private boolean sameScores(Match old, Change change) {
        return Objects.equals(old.firstScore(), change.firstScore()) && Objects.equals(old.secondScore(), change.secondScore());
    }
    private static void fail(String key) { throw new InvalidStateException(key); }
}
