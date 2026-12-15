package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.registration.RegistrationSource;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface TeamPlayoffReads {
    List<Round> rounds(long tournamentId, TournamentPhase phase);
    Optional<Match> match(long matchId);
    List<Match> matches(long tournamentId);
    List<Match> matches(long tournamentId, TournamentPhase phase);
    List<Match> stageMatches(long tournamentId, PlayoffStage stage);
    Optional<Team> team(long teamId);
    List<Team> teams(long tournamentId);
    List<Team> activeTeams(long tournamentId);
    List<Team> ranking(long tournamentId);
    Set<Long> conductIds(List<Long> tournamentIds);

    OpponentFacts opponentFacts(long tournamentId);

    record OpponentFacts(List<OpponentMatch> matches, List<OpponentTeam> ranking) {
        public OpponentFacts {
            matches = List.copyOf(matches);
            ranking = List.copyOf(ranking);
        }
    }

    @Value
    class OpponentMatch {
        Long id;
        Integer matchNumber;
        Integer courtNumber;
        AmericanoRoundStatus status;
        Long team1Id;
        Long team2Id;
        Integer team1Games;
        Integer team2Games;
        PlayoffStage playoffStage;
        Boolean pairingConfirmed;
        Long nextMatchId;
        Integer nextMatchSlot;
        boolean completed;
        Boolean firstWinner;
        boolean team1Winner;
    }

    @Value
    class OpponentTeam {
        Long id;
        Integer teamNumber;
        String displayName;
        AmericanoPlayerStatus status;
        Integer matchesPlayed;
        Integer matchesWon;
    }

    @Value
    @Builder
    class Round {
        Long id;
        Long tournamentId;
        Integer roundNumber;
        AmericanoRoundStatus status;
        Integer courts;
        Integer pointsPerMatch;
        String note;
        LocalDateTime startedAt;
        LocalDateTime completedAt;

        public boolean isCompleted() {
            return status == AmericanoRoundStatus.COMPLETED;
        }
    }

    @Value
    @Builder
    class Player {
        Long id;
        String nombre;
        String apellido;
        String email;
        String telefono;
        Nivel nivelJugador;
        PlayingSide playingSide;

        public String fullName() {
            return nombre + " " + apellido;
        }
    }

    @Value
    @Builder
    class Team {
        Long id;
        Long tournamentId;
        Player player1;
        Player player2;
        String player2Name;
        String player2Phone;
        Integer teamNumber;
        Integer currentPosition;
        AmericanoPlayerStatus status;
        Integer totalScore;
        Integer matchesPlayed;
        Integer matchesWon;
        Integer matchesLost;
        Integer matchesDrawn;
        Integer pointsScored;
        Integer pointsConceded;
        Integer setsWon;
        Integer setsLost;
        Integer gamesWon;
        Integer gamesLost;
        RegistrationSource registrationSource;
        Boolean hasPaid;
        Boolean attended;
        String adminComment;
        LocalDateTime readyAt;
        LocalDateTime waitingStoppedAt;
        LocalDateTime plannedStart;
        LocalDateTime finishedAt;
        TournamentStatus tournamentStatus;

        public int getPointDifference() {
            return pointsScored - pointsConceded;
        }

        public int getSetDifference() {
            return setsWon - setsLost;
        }

        public int getGameDifference() {
            return gamesWon - gamesLost;
        }

        public String getDisplayName() {
            String first = player1 == null ? "?" : player1.fullName();
            String second = player2 == null ? player2Name : player2.fullName();
            return first + " / " + (second == null ? "?" : second);
        }
    }

    record TeamSlot(Integer number, String guestName, Long tournamentId, Long captainId) {}

    @Value
    @Builder
    class Match {
        Long id;
        Long tournamentId;
        Long roundId;
        TournamentPhase phase;
        Integer matchNumber;
        Integer courtNumber;
        AmericanoRoundStatus status;
        Long team1Id;
        Long team2Id;
        Player team1Player1;
        Player team1Player2;
        Player team2Player1;
        Player team2Player2;
        TeamSlot team1;
        TeamSlot team2;
        Integer team1Score;
        Integer team2Score;
        Integer team1Games;
        Integer team2Games;
        String note;
        PlayoffStage playoffStage;
        Boolean playoffPlayStarted;
        Boolean priority;
        Boolean pairingConfirmed;
        Long nextMatchId;
        Integer nextMatchSlot;
        LocalDateTime createdAt;
        LocalDateTime updatedAt;
        LocalDateTime startedAt;
        LocalDateTime completedAt;

        public boolean isCompleted() {
            return status == AmericanoRoundStatus.COMPLETED;
        }

        public boolean isInProgress() {
            return status == AmericanoRoundStatus.IN_PROGRESS;
        }

        public boolean isTeam1Winner() {
            return team1Score != null && team2Score != null && team1Score > team2Score;
        }

        public boolean isActive() {
            return isInProgress() || isQueued();
        }

        public boolean isQueued() {
            return status == AmericanoRoundStatus.QUEUED;
        }
    }
}
