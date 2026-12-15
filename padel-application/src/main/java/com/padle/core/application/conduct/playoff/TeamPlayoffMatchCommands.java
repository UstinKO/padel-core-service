package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.EventState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.service.americano.EarlyPlayoffSeeding;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Переходы квалификационных и отборочных матчей в транзакции проведения. */
public final class TeamPlayoffMatchCommands {
    /** Значение по умолчанию для лениво создаваемого раунда квалификации. */
    public static final int DEFAULT_COURTS = 2;

    private final TeamPlayoffWrites storage;

    public TeamPlayoffMatchCommands(TeamPlayoffWrites storage) {
        this.storage = storage;
    }

    public RoundState initializeQualification(EventState tournament, int courts) {
        int teamCount = storage.teams(tournament.getId(), AmericanoPlayerStatus.ACTIVE).size();
        if (teamCount < 2) {
            throw ConductCommandFailure.rejected(
                    "Se necesitan al menos 2 equipos para la calificación. Actuales: " + teamCount);
        }
        return qualificationRound(tournament, courts);
    }

    public MatchState createQualificationMatch(EventState tournament, TeamState first, TeamState second,
                                              Integer courtNumber, String approvedOverrideReason,
                                              Runnable validateSchedule) {
        RoundState round = qualificationRound(tournament, null);
        int matchNumber = nextMatchNumber(round.getId());
        validateSchedule.run();
        var proposed = storage.createMatch(MatchDraft.builder()
                .round(round)
                .tournament(tournament)
                .matchNumber(matchNumber)
                .team1Id(first.getId())
                .team2Id(second.getId())
                .team1Player1(first.getPlayer1())
                .team1Player2(first.getPlayer2())
                .team2Player1(second.getPlayer1())
                .team2Player2(second.getPlayer2())
                .isDoubles(true)
                .status(courtNumber == null ? AmericanoRoundStatus.QUEUED : AmericanoRoundStatus.IN_PROGRESS)
                .startedAt(courtNumber == null ? null : LocalDateTime.now())
                .courtNumber(courtNumber)
                .note(first.getDisplayName() + " vs " + second.getDisplayName())
                .build());
        proposed.setPairingConfirmed(true);
        proposed.setPairingOverrideReason(approvedOverrideReason);
        return storage.saveMatch(proposed);
    }

    private RoundState qualificationRound(EventState tournament, Integer courts) {
        if (tournament.getTeamWaitingStartAt() == null && tournament.getFechaInicio() != null && tournament.getHoraInicio() != null) {
            tournament.setTeamWaitingStartAt(tournament.getTeamWaitingPlannedStart());
            storage.saveTournament(tournament);
        }
        List<RoundState> existing = storage.rounds(
                tournament.getId(), TournamentPhase.QUALIFICATION);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        RoundState round = storage.createRound(RoundDraft.builder()
                .tournament(tournament)
                .roundNumber(1)
                .status(AmericanoRoundStatus.IN_PROGRESS)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(courts != null ? courts : DEFAULT_COURTS)
                .phase(TournamentPhase.QUALIFICATION)
                .note("Calificación")
                .build());
        return storage.saveRound(round);
    }

    public int nextMatchNumber(Long roundId) {
        return storage.matchesInRound(roundId).stream()
                .mapToInt(MatchState::getMatchNumber)
                .max()
                .orElse(0) + 1;
    }

    public MatchState assignQueuedCourt(MatchState match, int courtNumber) {
        match.setPairingConfirmed(true);
        match.setCourtNumber(courtNumber);
        match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        if (match.getStartedAt() == null) {
            match.setStartedAt(LocalDateTime.now());
        }
        if (match.getPlayoffStage() != null) {
            match.setPlayoffPlayStarted(true);
        }
        return storage.saveMatch(match);
    }

    public long removeFromQueue(MatchState match, LongConsumer protectEarlyQualification) {
        if (!match.isQueued()) {
            throw ConductCommandFailure.rejected("Este partido no está en la cola de espera");
        }
        Long tournamentId = match.getTournament().getId();
        protectEarlyQualification.accept(tournamentId);
        if (match.getPlayoffStage() != null) {
            throw ConductCommandFailure.rejected("team_playoff.early.fixed");
        }
        storage.deleteMatch(match);
        return tournamentId;
    }

    public boolean recordQualificationResult(MatchState match, int team1Games, int team2Games,
                                             BooleanSupplier playoffStarted) {
        if (match.getTeam1Id() == null || match.getTeam2Id() == null) {
            throw ConductCommandFailure.rejected("Este partido no tiene equipos asignados");
        }

        if (match.getRound().getPhase() != TournamentPhase.QUALIFICATION) {
            throw ConductCommandFailure.rejected("team_playoff.early.invalid_fixture");
        }

        if (match.isCompleted() && sameScore(match, team1Games, team2Games)) {
            return false;
        }
        if (!EarlyPlayoffSeeding.validScore(team1Games, team2Games)) {
            throw ConductCommandFailure.rejected("team_playoff.early.invalid_score");
        }
        if (match.isCompleted()) {
            if (playoffStarted.getAsBoolean()) {
                throw ConductCommandFailure.rejected("conduct.history.qualification_dependency");
            }
            revertSetStats(match);
        }

        persistScore(match, team1Games, team2Games);
        applySetStats(match);
        return true;
    }

    public PlayoffScoreChange recordPlayoffResult(MatchState match, int team1Games, int team2Games,
                                                 BooleanSupplier hasSeededDependentMatch) {
        if (match.getPlayoffStage() == null || match.getRound().getPhase() != TournamentPhase.PLAYOFF) {
            throw ConductCommandFailure.rejected("team_playoff.early.invalid_playoff");
        }
        if (team1Games == team2Games) {
            throw ConductCommandFailure.rejected("No se permiten empates en playoff");
        }
        if (!match.isCompleted() && !match.isInProgress()) {
            throw ConductCommandFailure.rejected("team_playoff.early.play_on_court");
        }

        boolean correction = match.isCompleted();
        boolean sameWinner = correction && (match.getTeam1Games() > match.getTeam2Games()) == (team1Games > team2Games);
        if (correction) {
            if (sameScore(match, team1Games, team2Games)) {
                return PlayoffScoreChange.UNCHANGED;
            }
            if (!sameWinner && hasSeededDependentMatch.getAsBoolean()) {
                throw ConductCommandFailure.rejected("conduct.history.playoff_dependency");
            }
        }

        persistScore(match, team1Games, team2Games);
        return sameWinner ? PlayoffScoreChange.SAME_WINNER : PlayoffScoreChange.ADVANCE;
    }

    private void persistScore(MatchState match, int team1Games, int team2Games) {
        if (!match.isCompleted() && match.getCompletedAt() == null) {
            match.setCompletedAt(LocalDateTime.now());
        }
        match.setTeam1Games(team1Games);
        match.setTeam2Games(team2Games);
        match.setTeam1Score(team1Games > team2Games ? 1 : 0);
        match.setTeam2Score(team2Games > team1Games ? 1 : 0);
        match.setStatus(AmericanoRoundStatus.COMPLETED);
        storage.saveMatch(match);
    }

    private static boolean sameScore(MatchState match, int team1Games, int team2Games) {
        return Objects.equals(match.getTeam1Games(), team1Games) && Objects.equals(match.getTeam2Games(), team2Games);
    }

    private void applySetStats(MatchState match) {
        int g1 = match.getTeam1Games();
        int g2 = match.getTeam2Games();

        storage.team(match.getTeam1Id())
                .ifPresent(t -> { t.addSetMatchResult(g1, g2); storage.saveTeam(t); });

        storage.team(match.getTeam2Id())
                .ifPresent(t -> { t.addSetMatchResult(g2, g1); storage.saveTeam(t); });
    }

    private void revertSetStats(MatchState match) {
        int g1 = match.getTeam1Games();
        int g2 = match.getTeam2Games();

        storage.team(match.getTeam1Id())
                .ifPresent(t -> { t.revertSetMatchResult(g1, g2); storage.saveTeam(t); });

        storage.team(match.getTeam2Id())
                .ifPresent(t -> { t.revertSetMatchResult(g2, g1); storage.saveTeam(t); });
    }

    public void closeFinal(EventState tournament, TeamState champion, TeamState runnerUp) {
        champion.setCurrentPosition(1);
        runnerUp.setCurrentPosition(2);
        storage.saveTeam(champion);
        storage.saveTeam(runnerUp);

        tournament.setEstado(TournamentStatus.FINALIZADO);
        if (tournament.getTeamWaitingFinishedAt() == null) {
            tournament.setTeamWaitingFinishedAt(LocalDateTime.now());
        }
        storage.saveTournament(tournament);
    }

    public enum PlayoffScoreChange {
        UNCHANGED,
        SAME_WINNER,
        ADVANCE
    }
}
