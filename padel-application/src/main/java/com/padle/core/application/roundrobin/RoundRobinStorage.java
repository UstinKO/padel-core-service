package com.padle.core.application.roundrobin;

import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.americano.TournamentPhase;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Данные кругового проведения. Записи выполняются в транзакции вызывающего сценария. */
public interface RoundRobinStorage {
    List<Team> teams(long tournamentId);
    Optional<Team> team(long teamId);
    Optional<Team> teamByFirstPlayer(long tournamentId, long playerId);
    Optional<Team> teamByPlayer(long tournamentId, long playerId);
    List<Team> addTeams(long tournamentId, List<Team> teams);
    void saveStatistics(Team team);

    List<Round> rounds(long tournamentId);
    Optional<Round> round(long roundId);
    Optional<Integer> maxRoundNumber(long tournamentId);
    boolean hasCircleRounds(long tournamentId);
    long completedMatches(long roundId);
    long totalMatches(long roundId);
    Round addRound(Round round);
    void saveRound(Round round);

    Optional<Match> match(long matchId);
    List<Match> matches(long tournamentId);
    List<Match> roundMatches(long roundId);
    List<Match> additionalMatches(long tournamentId);
    Match addMatch(Match match);
    void saveResult(Match match);

    RoundRobinReadSet initializedRanking(long tournamentId, List<Team> teams, List<Round> rounds);

    @Getter
    @Setter
    @Builder
    class Team {
        private Long id;
        private Long tournamentId;
        private PlayerName player1;
        private PlayerName player2;
        private String player2Name;
        private String player2Phone;
        private Integer teamNumber;
        private Integer currentPosition;
        @Builder.Default private AmericanoPlayerStatus status = AmericanoPlayerStatus.ACTIVE;
        @Builder.Default private Integer totalScore = 0;
        @Builder.Default private Integer matchesPlayed = 0;
        @Builder.Default private Integer matchesWon = 0;
        @Builder.Default private Integer matchesLost = 0;
        @Builder.Default private Integer matchesDrawn = 0;
        @Builder.Default private Integer pointsScored = 0;
        @Builder.Default private Integer pointsConceded = 0;
        @Builder.Default private Integer setsWon = 0;
        @Builder.Default private Integer setsLost = 0;
        @Builder.Default private Integer gamesWon = 0;
        @Builder.Default private Integer gamesLost = 0;

        public Integer getGameDifference() {
            return gamesWon - gamesLost;
        }

        public String getDisplayName() {
            String first = player1 == null ? "?" : player1.fullName();
            String second = player2 == null ? player2Name : player2.fullName();
            return first + " / " + (second == null ? "?" : second);
        }
    }

    @Getter
    @Setter
    @Builder
    class Round {
        private Long id;
        private Long tournamentId;
        private Integer roundNumber;
        @Builder.Default private AmericanoRoundStatus status = AmericanoRoundStatus.PENDING;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private Integer pointsPerMatch;
        private Integer courts;
        private String note;
        private TournamentPhase phase;
        private RoundRobinScoringMode scoringMode;
        @Builder.Default private List<Match> matches = new ArrayList<>();

        public boolean isCompleted() {
            return status == AmericanoRoundStatus.COMPLETED;
        }

        public void start(LocalDateTime at) {
            status = AmericanoRoundStatus.IN_PROGRESS;
            startedAt = at;
        }

        public void complete(LocalDateTime at) {
            status = AmericanoRoundStatus.COMPLETED;
            completedAt = at;
        }
    }

    @Getter
    @Setter
    @Builder
    class Match {
        private Long id;
        private Long tournamentId;
        private Round round;
        private Integer matchNumber;
        private Long team1Id;
        private Long team2Id;
        private PlayerName team1Player1;
        private PlayerName team1Player2;
        private PlayerName team2Player1;
        private PlayerName team2Player2;
        private Integer team1Score;
        private Integer team2Score;
        @Builder.Default private AmericanoRoundStatus status = AmericanoRoundStatus.PENDING;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private Integer courtNumber;
        private Integer placementStart;
        private String note;
        private UUID roundRobinRequestId;

        public boolean isCompleted() {
            return status == AmericanoRoundStatus.COMPLETED;
        }

        public boolean isActive() {
            return status == AmericanoRoundStatus.IN_PROGRESS || status == AmericanoRoundStatus.QUEUED;
        }

        public void complete(int first, int second, LocalDateTime at) {
            team1Score = first;
            team2Score = second;
            status = AmericanoRoundStatus.COMPLETED;
            if (completedAt == null) {
                completedAt = at;
            }
        }
    }
}
