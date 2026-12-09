package com.padle.core.application.conduct.americano;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Данные проведения и операции записи в транзакции вызывающего сценария. */
public interface AmericanoConduct {
    List<PlayerState> players(long tournamentId);

    List<PlayerState> activePlayers(long tournamentId);

    Optional<PlayerState> player(long tournamentId, long playerId);

    List<PlayerState> activeRanking(long tournamentId);

    boolean initialized(long tournamentId);

    int activePlayerCount(long tournamentId);

    void addPlayers(List<PlayerState> players);

    void savePlayer(PlayerState player);

    /** Общие данные раундов и матчей индивидуального и парных форматов. */
    List<RoundState> rounds(long tournamentId);

    Optional<RoundState> round(long roundId);

    Optional<MatchState> match(long matchId);

    List<MatchState> matches(long tournamentId);

    List<MatchState> roundMatches(long roundId);

    List<MatchState> playerMatches(long tournamentId, long playerId);

    int maxRoundNumber(long tournamentId);

    int completedRoundCount(long tournamentId);

    int completedMatchCount(long roundId);

    RoundState addRound(RoundState round);

    void addMatches(long roundId, List<MatchState> matches);

    void saveRound(RoundState round);

    void saveMatch(MatchState match);

    void finish(long tournamentId, AmericanoFinalOrder order);

    @Getter
    @Setter
    @Builder
    class PlayerState {
        private Long id;
        private Long tournamentId;
        private Profile player;
        private Integer initialPosition;
        private Integer currentPosition;
        @Builder.Default
        private AmericanoPlayerStatus status = AmericanoPlayerStatus.ACTIVE;
        @Builder.Default
        private Integer totalScore = 0;
        @Builder.Default
        private Integer matchesPlayed = 0;
        @Builder.Default
        private Integer matchesWon = 0;
        @Builder.Default
        private Integer matchesLost = 0;
        @Builder.Default
        private Integer matchesDrawn = 0;
        @Builder.Default
        private Integer pointsScored = 0;
        @Builder.Default
        private Integer pointsConceded = 0;
        @Builder.Default
        private Integer byeCount = 0;
        private Integer lastByeRound;
        @Builder.Default
        private Integer uniquePartners = 0;
        @Builder.Default
        private Integer uniqueOpponents = 0;
        private LocalDateTime droppedOutAt;
        private String droppedOutReason;

        public Integer getPointDifference() {
            return pointsScored - pointsConceded;
        }

        public void addResult(int scored, int conceded) {
            changeResult(scored, conceded, 1);
        }

        public void revertResult(int scored, int conceded) {
            changeResult(scored, conceded, -1);
        }

        private void changeResult(int scored, int conceded, int direction) {
            pointsScored += scored * direction;
            pointsConceded += conceded * direction;
            totalScore += scored * direction;
            matchesPlayed += direction;
            if (scored > conceded) {
                matchesWon += direction;
            } else if (scored < conceded) {
                matchesLost += direction;
            } else {
                matchesDrawn += direction;
            }
        }
    }

    @Getter
    @Setter
    @Builder
    class RoundState {
        private Long id;
        private Long tournamentId;
        private Integer roundNumber;
        private AmericanoRoundStatus status;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private Integer pointsPerMatch;
        private Boolean isDoubles;
        private Integer courts;
        private String note;
        @Builder.Default
        private List<MatchState> matches = List.of();

        public void start(LocalDateTime at) {
            status = AmericanoRoundStatus.IN_PROGRESS;
            startedAt = at;
        }

        public void complete(LocalDateTime at) {
            status = AmericanoRoundStatus.COMPLETED;
            completedAt = at;
        }

        public int getTotalMatches() {
            return matches.size();
        }

        public int getCompletedMatches() {
            return (int) matches.stream().filter(MatchState::isCompleted).count();
        }
    }

    record PlayerName(Long id, String nombre, String apellido) {
        public static PlayerName from(Profile profile) {
            return new PlayerName(profile.id(), profile.nombre(), profile.apellido());
        }

        public String fullName() {
            return nombre + " " + apellido;
        }
    }

    @Getter
    @Setter
    @Builder
    class MatchState {
        private Long id;
        private Long tournamentId;
        private Long roundId;
        private Integer roundNumber;
        private Integer pointsPerMatch;
        private Integer matchNumber;
        private PlayerName team1Player1;
        private PlayerName team1Player2;
        private PlayerName team2Player1;
        private PlayerName team2Player2;
        private Integer team1Score;
        private Integer team2Score;
        private Boolean isDoubles;
        private AmericanoRoundStatus status;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private Integer courtNumber;
        private String note;
        private Long team1Id;
        private Long team2Id;
        private PlayoffStage playoffStage;
        private Integer team1Games;
        private Integer team2Games;
        @Builder.Default
        private Boolean playoffPlayStarted = false;
        @Builder.Default
        private Boolean priority = false;

        public void complete(int first, int second, LocalDateTime at) {
            team1Score = first;
            team2Score = second;
            status = AmericanoRoundStatus.COMPLETED;
            if (completedAt == null) {
                completedAt = at;
            }
        }

        public boolean isCompleted() {
            return status == AmericanoRoundStatus.COMPLETED;
        }

        public boolean isTeam1Winner() {
            return team1Score != null && team2Score != null && team1Score > team2Score;
        }

        public String getTeam1DisplayName() {
            return displayName(team1Player1, team1Player2);
        }

        public String getTeam2DisplayName() {
            return displayName(team2Player1, team2Player2);
        }

        private String displayName(PlayerName first, PlayerName second) {
            String name = playerName(first);
            return Boolean.TRUE.equals(isDoubles) ? name + " / " + playerName(second) : name;
        }

        private static String playerName(PlayerName player) {
            return player == null ? "?" : player.fullName();
        }
    }
}
