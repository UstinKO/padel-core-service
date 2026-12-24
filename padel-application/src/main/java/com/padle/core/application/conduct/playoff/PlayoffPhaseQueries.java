package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.PlayoffConduct.EarlyMatch;
import com.padle.core.application.conduct.playoff.PlayoffConduct.EarlyPlayoff;
import com.padle.core.application.conduct.playoff.PlayoffConduct.EarlyTeam;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Player;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Fixture;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Pair;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Standing;
import com.padle.core.engines.playoff.PlayoffFormat;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Состояние этапов и предварительный посев по сыгранным квалификационным встречам. */
@RequiredArgsConstructor
public class PlayoffPhaseQueries {
    private final TeamPlayoffReads reads;
    private final PlayoffMatchingEngine matchingEngine;
    private final TeamQualificationScheduling qualificationScheduling;

    static boolean isAttended(Team team) {
        return Boolean.TRUE.equals(team.getAttended()) && (team.getPlayer2() != null
                || (team.getPlayer2Name() != null && !team.getPlayer2Name().isBlank()));
    }

    public boolean isQualificationStarted(Long tournamentId) {
        return !getQualRounds(tournamentId).isEmpty();
    }

    public boolean isPlayoffStarted(Long tournamentId) {
        return !getPlayoffRounds(tournamentId).isEmpty();
    }

    Stream<Team> activeRankedTeams(long tournamentId) {
        return reads.ranking(tournamentId).stream().filter(team -> team.getStatus() == AmericanoPlayerStatus.ACTIVE);
    }

    /** Команда отыграла оба квалификационных матча — её группа (2-0/1-1/0-2) окончательно известна. */
    boolean isSettled(Integer played) {
        return played != null && played >= 2;
    }

    public EarlyPlayoff earlyPlayoff(Long tournamentId, Long firstId, Long secondId) {
        Pair manual = firstId != null && secondId != null ? Pair.of(firstId, secondId) : null;
        List<Team> teams = activeRankedTeams(tournamentId).toList();
        int total = teams.size();
        if (isQualificationDone(tournamentId)) {
            return earlySemifinal(tournamentId, manual);
        }
        if (total <= PlayoffFormat.MIN_TEAMS_WITH_TABLE || total > PlayoffFormat.MAX_TEAMS_WITH_TABLE
                || !isQualificationStarted(tournamentId) || isQualificationDone(tournamentId)
                || (isPlayoffStarted(tournamentId)
                    && getPlayoffRounds(tournamentId).stream()
                            .noneMatch(round -> EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(round.getNote())))) {
            return new EarlyPlayoff(false, 0, 0, List.of(), List.of(), List.of(), List.of(), null, null, List.of(), false);
        }

        List<Match> fixtures = reads.matches(tournamentId);
        var activeIds = teams.stream().map(Team::getId).collect(Collectors.toSet());
        var scheduled = fixtures.stream()
                .filter(m -> m.getPhase() == TournamentPhase.QUALIFICATION)
                .filter(m -> m.isCompleted() || m.isActive())
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .toList();
        List<Fixture> remaining = scheduled.stream().filter(m -> !m.isCompleted())
                .filter(m -> activeIds.contains(m.getTeam1Id()) && activeIds.contains(m.getTeam2Id()))
                .map(m -> new Fixture(m.getId(), m.getTeam1Id(), m.getTeam2Id())).toList();
        Map<Long, Long> plannedCount = scheduled.stream()
                .filter(m -> m.isCompleted() || (activeIds.contains(m.getTeam1Id()) && activeIds.contains(m.getTeam2Id())))
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id()))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        int remainingMatches = (int) teams.stream().mapToLong(t -> Math.max(0, 2 - t.getMatchesPlayed())).sum() / 2;

        var busy = fixtures.stream().filter(m -> m.isActive() || m.getPlayoffStage() != null)
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id())).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        var busyPlayers = fixtures.stream().filter(Match::isActive)
                .flatMap(m -> Stream.of(m.getTeam1Player1(), m.getTeam1Player2(),
                        m.getTeam2Player1(), m.getTeam2Player2()))
                .filter(Objects::nonNull).map(Player::getId).collect(Collectors.toSet());
        var occupiedCourts = fixtures.stream().filter(Match::isInProgress)
                .map(Match::getCourtNumber).filter(Objects::nonNull).collect(Collectors.toSet());
        var freeCourts = IntStream.rangeClosed(1, getConfiguredCourts(tournamentId))
                .filter(court -> !occupiedCourts.contains(court)).boxed().toList();
        var ready = teams.stream().filter(team -> isSettled(team.getMatchesPlayed())).filter(PlayoffPhaseQueries::isAttended)
                .filter(t -> t.getPlayer1() != null && (t.getPlayer2() != null || t.getPlayer2Name() != null))
                .filter(t -> !busy.contains(t.getId()))
                .filter(t -> Stream.of(t.getPlayer1(), t.getPlayer2()).filter(Objects::nonNull)
                        .noneMatch(p -> busyPlayers.contains(p.getId()))).toList();
        var eligible = new LinkedHashSet<Pair>();
        for (int i = 0; i < ready.size(); i++) {
            for (int j = i + 1; j < ready.size(); j++) {
                if (!sharePlayer(ready.get(i), ready.get(j))) {
                    eligible.add(Pair.of(ready.get(i).getId(), ready.get(j).getId()));
                }
            }
        }

        boolean completeSchedule = teams.stream().allMatch(t -> plannedCount.getOrDefault(t.getId(), 0L) == 2);
        boolean eligibleManual = manual != null && eligible.contains(manual);
        var standings = teams.stream()
                .map(team -> new Standing(team.getId(), team.getSetsWon(), team.getGamesWon(), team.getGamesLost()))
                .toList();
        var result = completeSchedule && !remaining.isEmpty()
                ? new EarlyPlayoffSeeding(matchingEngine).evaluate(standings, remaining,
                    opponentsForPairs(scheduled.stream().map(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id()))),
                    eligible, eligibleManual ? manual : null, fixedEarlyReadPairs(tournamentId, fixtures))
                : EarlyPlayoffSeeding.Result.unavailable();

        var byId = ready.stream().collect(Collectors.toMap(Team::getId, Function.identity()));
        var suggestions = result.stable().stream().filter(pair -> !previousMeeting(fixtures, pair))
                .map(pair -> new EarlyMatch(earlyTeam(byId.get(pair.first())), earlyTeam(byId.get(pair.second()))))
                .toList();
        String reason = !completeSchedule ? "schedule" : eligible.isEmpty() ? "teams"
                : result.limited() ? "limit" : "results";
        String status = manual == null ? null
                : !eligibleManual ? "teams"
                : result.manualBye() ? "bye"
                : !result.exhaustive() ? reason
                : previousMeeting(fixtures, manual) ? "rematch"
                : result.manualRemainderUnsafe() ? "remainder"
                : result.stable().contains(manual) ? "safe"
                : result.exhaustive() ? "override" : reason;
        var pendingMatchNumbers = scheduled.stream().filter(m -> !m.isCompleted())
                .map(Match::getMatchNumber).toList();
        return new EarlyPlayoff(true, (int) teams.stream().filter(team -> isSettled(team.getMatchesPlayed())).count(),
                remainingMatches, freeCourts, ready.stream().map(this::earlyTeam).toList(), suggestions,
                pendingMatchNumbers, reason, status, EarlyPlayoffSeeding.projectedByes(standings).stream()
                        .map(id -> teams.stream().filter(team -> id.equals(team.getId())).findFirst().orElseThrow())
                        .map(this::earlyTeam).toList(), false, result.consequences().stream().map(pair ->
                                new EarlyMatch(earlyTeam(teams.stream().filter(t -> t.getId() == pair.first()).findFirst().orElseThrow()),
                                        earlyTeam(teams.stream().filter(t -> t.getId() == pair.second()).findFirst().orElseThrow()))).toList());
    }

    private boolean previousMeeting(List<Match> matches, Pair pair) {
        return matches.stream().anyMatch(match -> match.isCompleted()
                && match.getTeam1Id() != null && match.getTeam2Id() != null
                && pair.equals(Pair.of(match.getTeam1Id(), match.getTeam2Id())));
    }

    private EarlyPlayoff earlySemifinal(Long tournamentId, Pair manual) {
        var quarters = reads.stageMatches(tournamentId, PlayoffStage.QUARTER_FINAL);
        var semifinals = reads.stageMatches(tournamentId, PlayoffStage.SEMI_FINAL);
        int pending = (int) quarters.stream().filter(match -> !match.isCompleted()).count();
        boolean available = quarters.size() == 4 && pending > 0 && pending <= 2
                && semifinals.size() == 2 && semifinals.stream().allMatch(match -> match.getTeam1Id() == null
                        && match.getTeam2Id() == null);
        if (!available) {
            return new EarlyPlayoff(false, 0, 0, List.of(), List.of(), List.of(), List.of(), null, null, List.of(), false);
        }
        var ready = quarters.stream().filter(Match::isCompleted)
                .filter(match -> match.getTeam1Games() != null && match.getTeam2Games() != null)
                .map(match -> match.getTeam1Games() > match.getTeam2Games() ? match.getTeam1Id() : match.getTeam2Id())
                .filter(Objects::nonNull).flatMap(id -> reads.team(id).stream()).filter(PlayoffPhaseQueries::isAttended).toList();
        var played = reads.matches(tournamentId);
        var occupied = getActiveMatches(tournamentId).stream().map(Match::getCourtNumber).collect(Collectors.toSet());
        var courts = IntStream.rangeClosed(1, getConfiguredCourts(tournamentId))
                .filter(court -> !occupied.contains(court)).boxed().toList();
        var pairs = new ArrayList<EarlyMatch>();
        String status = manual == null ? null : "teams";
        for (int first = 0; first < ready.size(); first++) {
            for (int second = first + 1; second < ready.size(); second++) {
                Team a = ready.get(first);
                Team b = ready.get(second);
                if (sharePlayer(a, b)) continue;
                Pair pair = Pair.of(a.getId(), b.getId());
                boolean rematch = previousMeeting(played, pair);
                if (pair.equals(manual)) status = rematch ? "rematch" : "safe";
                if (!rematch) pairs.add(new EarlyMatch(earlyTeam(a), earlyTeam(b)));
            }
        }
        return new EarlyPlayoff(true, ready.size(), pending, courts, ready.stream().map(this::earlyTeam).toList(),
                pairs, List.of(), pairs.isEmpty() ? "rematch" : null, status, List.of(), true);
    }

    private Set<Pair> fixedEarlyReadPairs(Long tournamentId, List<Match> matches) {
        var rounds = getPlayoffRounds(tournamentId);
        return rounds.stream().filter(round -> EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(round.getNote())).findFirst()
                .or(() -> rounds.stream().filter(round -> EarlyPlayoffSeeding.CLOSED_ROUND_NOTE.equals(round.getNote())).findFirst())
                .stream().flatMap(round -> matches.stream().filter(match -> round.getId().equals(match.getRoundId())))
                .map(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id())).collect(Collectors.toSet());
    }

    private boolean sharePlayer(Team first, Team second) {
        return Stream.of(first.getPlayer1(), first.getPlayer2()).filter(Objects::nonNull)
                .map(Player::getId)
                .anyMatch(id -> Stream.of(second.getPlayer1(), second.getPlayer2()).filter(Objects::nonNull)
                        .map(Player::getId).anyMatch(id::equals));
    }

    public boolean hasEarlyBracket(Long tournamentId) {
        return getPlayoffRounds(tournamentId).stream()
                .anyMatch(round -> EarlyPlayoffSeeding.isEarlyRoundNote(round.getNote()));
    }

    private EarlyTeam earlyTeam(Team team) {
        return new EarlyTeam(team.getId(), team.getTeamNumber(), team.getDisplayName());
    }

    Map<Long, Set<Long>> opponentsForPairs(Stream<Pair> fixtures) {
        Map<Long, Set<Long>> opponents = new HashMap<>();
        fixtures.forEach(pair -> {
            opponents.computeIfAbsent(pair.first(), id -> new HashSet<>()).add(pair.second());
            opponents.computeIfAbsent(pair.second(), id -> new HashSet<>()).add(pair.first());
        });
        return opponents;
    }

    public List<Round> getQualRounds(Long tournamentId) {
        return reads.rounds(tournamentId, TournamentPhase.QUALIFICATION);
    }

    public List<Round> getPlayoffRounds(Long tournamentId) {
        return reads.rounds(tournamentId, TournamentPhase.PLAYOFF);
    }

    /**
     * Число кортов, сконфигурированное для турнира — берётся из раунда квалификации,
     * если он уже создан (см. {@link #initQualification}), иначе используется значение по умолчанию.
     */
    public int getConfiguredCourts(Long tournamentId) {
        return reads.rounds(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .findFirst()
                .map(Round::getCourts)
                .orElse(TeamPlayoffMatchCommands.DEFAULT_COURTS);
    }

    /** Все матчи турнира, которые сейчас идут (любой фазы) — используется для определения занятости кортов. */
    public List<Match> getActiveMatches(Long tournamentId) {
        return reads.matches(tournamentId)
                .stream()
                .filter(Match::isInProgress)
                .toList();
    }

    public boolean isQualificationDone(Long tournamentId) {
        if (qualificationScheduling.hasPendingRoster(tournamentId)) return false;
        var quals = getQualRounds(tournamentId);
        if (quals.isEmpty()) return false;
        return quals.stream().allMatch(r -> r.getStatus() == AmericanoRoundStatus.COMPLETED);
    }

    boolean canInitPlayoff(Long tournamentId) {
        return !isPlayoffStarted(tournamentId) && isQualificationDone(tournamentId)
                && activeRankedTeams(tournamentId).limit(2).count() >= 2;
    }
}
