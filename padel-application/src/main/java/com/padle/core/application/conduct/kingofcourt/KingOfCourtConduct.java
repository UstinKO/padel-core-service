package com.padle.core.application.conduct.kingofcourt;

import com.padle.core.application.conduct.history.ConductResultTarget;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Данные и операции хранения для команд и чтения проведения King of Court. */
public interface KingOfCourtConduct {
    Optional<Event> event(long tournamentId);

    Roster roster(long tournamentId);

    Optional<Run> run(long kingId);

    Optional<Run> preferredRun(long tournamentId);

    Optional<Run> viewRun(long tournamentId);

    List<Round> rounds(Run run);

    Optional<Round> round(long roundId);

    Optional<Court> court(Round round, int courtNumber);

    Optional<Result> result(long resultId);

    List<Result> resultsIn(Round round);

    boolean allResultsEntered(long roundId);

    int playerCount(long kingId);

    Optional<Stats> playerStats(long kingId, long playerId);

    List<Stats> ranking(long kingId);

    List<RawStats> rawStats(long kingId);

    void saveRun(Run run);

    void saveRound(Round round);

    void createCourt(Court court);

    void saveResult(Result result);

    void savePlayerStats(long kingId, Stats stats);

    void resetRound(Round round);

    void resetRun(long kingId, TournamentStatus tournamentStatus);

    record Event(Long id, String nombre, Boolean mostrarNivel, Boolean testTournament, TournamentType tipo,
                 TournamentStatus estado, TournamentAccessContext access) {
    }

    record Player(Long id, String nombreCompleto, Nivel nivelJugador, PlayingSide playingSide) {
    }

    record Roster(List<Player> confirmed, long waitlistCount) {
    }

    @Getter
    @Setter
    class Run implements ConductResultTarget {
        private Long id;
        private Event tournament;
        private Integer maxCourts;
        private Integer calibrationRounds;
        private Integer currentRound;
        private Boolean isActive;
        private Boolean isFinished;
        private String youtubeLink;
        private LocalDateTime startedAt;
        private LocalDateTime finishedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        @Override
        public ConductSubject conductSubject() {
            return ConductSubject.KING;
        }
    }

    @Getter
    @Setter
    class Round {
        private Long id;
        private Run tournamentKing;
        private Integer roundNumber;
        private Boolean isCompleted;
        private LocalDateTime createdAt;
        private LocalDateTime completedAt;
        private List<Court> courts = new ArrayList<>();
    }

    @Getter
    @Setter
    class Court {
        private Long id;
        private Round round;
        private Integer courtNumber;
        private List<Player> players = List.of();
        private List<Team> teams = List.of();
        private Result result;
    }

    record Team(Integer teamNumber, Player player1, Player player2) {
    }

    @Getter
    @Setter
    class Result {
        private Long id;
        private Court court;
        private Player winner1;
        private Player winner2;
        private Player loser1;
        private Player loser2;
        private Integer winnersScore;
        private Integer losersScore;

        public List<Player> getWinners() {
            return List.of(winner1, winner2);
        }

        public List<Player> getLosers() {
            return List.of(loser1, loser2);
        }
    }

    @Getter
    @Setter
    class Stats {
        private Long id;
        private Player player;
        private int totalPoints;
        private int bonusPoints;
        private int gamesPlayed;
        private int wins;
        private int losses;
    }

    record RawStats(long id, long kingId, long playerId, int totalPoints, int bonusPoints, int gamesPlayed,
                    int wins, int losses) {
    }
}
