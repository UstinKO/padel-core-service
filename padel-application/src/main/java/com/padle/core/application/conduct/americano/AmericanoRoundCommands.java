package com.padle.core.application.conduct.americano;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Команды индивидуального Americano в транзакции вызывающего сценария. */
public final class AmericanoRoundCommands {
    private final AmericanoConduct conduct;

    public AmericanoRoundCommands(AmericanoConduct conduct) {
        this.conduct = conduct;
    }

    public void startRound(RoundState round) {
        if (round.getStatus() != AmericanoRoundStatus.PENDING) {
            throw ConductCommandFailure.rejected(
                    "Round cannot be started. Current status: " + round.getStatus());
        }

        start(round);
    }

    public void startInitializedRounds(Long tournamentId) {
        conduct.rounds(tournamentId).forEach(this::start);
    }

    private void start(RoundState round) {
        round.start(LocalDateTime.now());
        round.getMatches().forEach(match -> {
            match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            conduct.saveMatch(match);
        });
        conduct.saveRound(round);
    }

    public void completeRound(RoundState round) {
        if (round.getStatus() != AmericanoRoundStatus.IN_PROGRESS) {
            throw ConductCommandFailure.rejected(
                    "Round cannot be completed. Current status: " + round.getStatus());
        }

        int completed = conduct.completedMatchCount(round.getId());
        if (completed < round.getMatches().size()) {
            throw ConductCommandFailure.rejected(String.format(
                    "Cannot complete round. Only %d of %d matches are completed",
                    completed, round.getMatches().size()));
        }

        round.complete(LocalDateTime.now());
        conduct.saveRound(round);

        updateUniquePartnersOpponents(round.getTournamentId());
        updatePlayerPositions(round.getTournamentId());
    }

    public MatchState recordResult(MatchState match, Integer first, Integer second,
                                   Consumer<Long> completeRound) {
        if (match.getStatus() == AmericanoRoundStatus.PENDING) {
            throw ConductCommandFailure.rejected(
                    "Match is not started. Current status: " + match.getStatus());
        }

        int team1Score = first;
        int team2Score = second;
        int limit = match.getPointsPerMatch();

        // Сумма очков двух команд == лимит матча
        if (team1Score + team2Score != limit) {
            throw ConductCommandFailure.rejected(String.format(
                    "Total points must equal %d. Current total: %d", limit, team1Score + team2Score));
        }

        if (match.isCompleted()) {
            if (Objects.equals(match.getTeam1Score(), team1Score) && Objects.equals(match.getTeam2Score(), team2Score)) {
                return match;
            }
            revertAllPlayerStats(match);
        }

        match.complete(team1Score, team2Score, LocalDateTime.now());
        conduct.saveMatch(match);

        // Начисляем очки всем 4 игрокам
        applyAllPlayerStats(match);

        // Автозавершение раунда если все матчи сыграны
        autoCompleteRound(match.getRoundId(), completeRound);

        return match;
    }

    private void applyAllPlayerStats(MatchState match) {
        Long tid = match.getTournamentId();
        int t1 = match.getTeam1Score();
        int t2 = match.getTeam2Score();

        // team1: оба игрока получают team1Score очков, соперник набрал team2Score
        applyPlayerStat(match.getTeam1Player1(), t1, t2, tid);
        applyPlayerStat(match.getTeam1Player2(), t1, t2, tid);
        // team2: оба игрока получают team2Score очков, соперник набрал team1Score
        applyPlayerStat(match.getTeam2Player1(), t2, t1, tid);
        applyPlayerStat(match.getTeam2Player2(), t2, t1, tid);
    }

    private void applyPlayerStat(PlayerName player, int scored, int conceded, Long tournamentId) {
        if (player == null) return;
        conduct.player(tournamentId, player.id())
                .ifPresent(ap -> {
                    ap.addResult(scored, conceded);
                    conduct.savePlayer(ap);
                });
    }

    private void revertAllPlayerStats(MatchState match) {
        Long tid = match.getTournamentId();
        int t1 = match.getTeam1Score();
        int t2 = match.getTeam2Score();

        revertPlayerStat(match.getTeam1Player1(), t1, t2, tid);
        revertPlayerStat(match.getTeam1Player2(), t1, t2, tid);
        revertPlayerStat(match.getTeam2Player1(), t2, t1, tid);
        revertPlayerStat(match.getTeam2Player2(), t2, t1, tid);
    }

    private void revertPlayerStat(PlayerName player, int scored, int conceded, Long tournamentId) {
        if (player == null) return;
        conduct.player(tournamentId, player.id())
                .ifPresent(ap -> {
                    ap.revertResult(scored, conceded);
                    conduct.savePlayer(ap);
                });
    }

    private void autoCompleteRound(Long roundId, Consumer<Long> completeRound) {
        conduct.round(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .ifPresent(round -> {
                    int completed = conduct.completedMatchCount(roundId);
                    if (completed == round.getMatches().size()) {
                        completeRound.accept(roundId);
                    }
                });
    }

    public void updateUniquePartnersOpponents(Long tournamentId) {
        List<PlayerState> players = conduct.players(tournamentId);
        List<MatchState> allMatches = conduct.matches(tournamentId)
                .stream()
                .filter(MatchState::isCompleted)
                .toList();

        for (PlayerState ap : players) {
            Long pid = ap.getPlayer().id();
            Set<Long> partners = new HashSet<>();
            Set<Long> opponents = new HashSet<>();

            for (MatchState match : allMatches) {
                Long t1p1 = idOf(match.getTeam1Player1());
                Long t1p2 = idOf(match.getTeam1Player2());
                Long t2p1 = idOf(match.getTeam2Player1());
                Long t2p2 = idOf(match.getTeam2Player2());

                if (pid.equals(t1p1)) {
                    if (t1p2 != null) partners.add(t1p2);
                    if (t2p1 != null) opponents.add(t2p1);
                    if (t2p2 != null) opponents.add(t2p2);
                } else if (pid.equals(t1p2)) {
                    if (t1p1 != null) partners.add(t1p1);
                    if (t2p1 != null) opponents.add(t2p1);
                    if (t2p2 != null) opponents.add(t2p2);
                } else if (pid.equals(t2p1)) {
                    if (t2p2 != null) partners.add(t2p2);
                    if (t1p1 != null) opponents.add(t1p1);
                    if (t1p2 != null) opponents.add(t1p2);
                } else if (pid.equals(t2p2)) {
                    if (t2p1 != null) partners.add(t2p1);
                    if (t1p1 != null) opponents.add(t1p1);
                    if (t1p2 != null) opponents.add(t1p2);
                }
            }

            ap.setUniquePartners(partners.size());
            ap.setUniqueOpponents(opponents.size());
            conduct.savePlayer(ap);
        }
    }

    public void updatePlayerPositions(Long tournamentId) {
        List<PlayerState> players = conduct.activeRanking(tournamentId);
        AtomicInteger pos = new AtomicInteger(1);
        players.forEach(p -> {
            p.setCurrentPosition(pos.getAndIncrement());
            conduct.savePlayer(p);
        });
    }

    public void withdrawPlayer(PlayerState ap, String reason) {
        if (ap.getStatus() != AmericanoPlayerStatus.ACTIVE) {
            throw ConductCommandFailure.rejected("Player is already not active");
        }

        ap.setStatus(AmericanoPlayerStatus.DROPPED_OUT);
        ap.setDroppedOutAt(LocalDateTime.now());
        ap.setDroppedOutReason(reason);
        conduct.savePlayer(ap);

        updatePlayerPositions(ap.getTournamentId());
    }

    public void changePointsLimit(RoundState round, int newLimit) {
        // Проверяем, есть ли уже завершенные матчи в этом раунде
        boolean hasCompleted = round.getMatches().stream().anyMatch(MatchState::isCompleted);
        if (hasCompleted) {
            throw ConductCommandFailure.rejected("Cannot change points limit for completed round");
        }

        // Получаем все раунды турнира
        List<RoundState> allRounds = conduct.rounds(round.getTournamentId());

        allRounds.stream()
                .dropWhile(next -> !next.getId().equals(round.getId()))
                .filter(next -> next.getMatches().stream().noneMatch(MatchState::isCompleted))
                .forEach(next -> {
                    next.setPointsPerMatch(newLimit);
                    conduct.saveRound(next);
                });
    }

    public void requireCompletedRounds(long tournamentId) {
        int total = conduct.maxRoundNumber(tournamentId);
        int completed = conduct.completedRoundCount(tournamentId);

        if (completed < total) {
            throw ConductCommandFailure.rejected(
                    "Cannot finish tournament. Some rounds are not completed.");
        }
    }

    private static Long idOf(PlayerName player) {
        return player == null ? null : player.id();
    }
}
