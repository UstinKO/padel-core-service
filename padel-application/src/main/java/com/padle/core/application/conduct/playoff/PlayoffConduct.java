package com.padle.core.application.conduct.playoff;

import java.util.List;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import java.time.LocalDateTime;

public interface PlayoffConduct {
    record EarlyTeam(long id, Integer number, String name) {}

    record EarlyMatch(EarlyTeam first, EarlyTeam second) {}

    record EarlyPlayoff(boolean available, int finishedTeams, int remainingMatches, List<Integer> freeCourts,
                               List<EarlyTeam> readyTeams, List<EarlyMatch> matches, List<Integer> pendingMatchNumbers,
                               String reason, String manualStatus, List<EarlyTeam> projectedByes, boolean semifinal,
                               List<EarlyMatch> consequences) {
        public EarlyPlayoff(boolean available, int finishedTeams, int remainingMatches, List<Integer> freeCourts,
                            List<EarlyTeam> readyTeams, List<EarlyMatch> matches, List<Integer> pendingMatchNumbers,
                            String reason, String manualStatus, List<EarlyTeam> projectedByes, boolean semifinal) {
            this(available, finishedTeams, remainingMatches, freeCourts, readyTeams, matches, pendingMatchNumbers,
                    reason, manualStatus, projectedByes, semifinal, List.of());
        }
    }

    record TeamPause(Long previousMatchId, Long nextMatchId, String fromStage, String toStage,
                            java.time.OffsetDateTime since, java.time.OffsetDateTime until, Long seconds, boolean current) {}

    record TeamWait(long teamId, int number, Long currentSeconds, long maximumSeconds, long totalSeconds,
                           LocalDateTime since, String reason, Long firstSeconds, boolean complete, String state,
                           List<TeamPause> intervals) {}

    record SchedulingState(LocalDateTime serverTime, List<TeamWait> teams, boolean completable, List<Long> affectedTeams) {}

    record MatchTeamChangeResult(MatchState match, String warning) {
    }

    record PairSafety(boolean safe, List<Long> affectedTeams) {}

    record QualificationPreview(boolean safe, boolean repeat, List<Long> affectedTeams, String reason) {}

    void removeTeam(Long teamId);

    TeamState markNoShow(Long teamId);

    TeamState cancelNoShow(Long teamId);

    boolean isQualificationStarted(Long tournamentId);

    boolean isPlayoffStarted(Long tournamentId);

    boolean canInitPlayoff(Long tournamentId);

    RoundState initQualification(Long tournamentId, int courts);

    MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber);

    MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber, boolean approvedOverride, String overrideReason);

    MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id);

    MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, boolean approvedOverride, String overrideReason);

    MatchState assignCourtToQueuedMatch(Long matchId, int courtNumber);

    void removeFromQueue(Long matchId);

    MatchState submitQualResult(Long matchId, int team1Games, int team2Games);

    EarlyPlayoff earlyPlayoff(Long tournamentId, Long firstId, Long secondId);

    MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court);

    MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court, boolean approvedOverride);

    MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court, boolean approvedOverride, String overrideReason);

    boolean hasEarlyBracket(Long tournamentId);

    void initPlayoff(Long tournamentId);

    void regeneratePlayoff(Long tournamentId);

    MatchState submitPlayoffResultForPair(Long matchId, int team1Games, int team2Games, Long expectedTeam1, Long expectedTeam2);

    List<Round> getQualRounds(Long tournamentId);

    List<Round> getPlayoffRounds(Long tournamentId);

    List<Match> getPlayoffMatches(Long tournamentId);

    int getConfiguredCourts(Long tournamentId);

    List<Match> getActiveMatches(Long tournamentId);

    SchedulingState qualificationSchedulingState(long tournamentId);

    MatchState confirmPlayoffPair(Long matchId, boolean approvedOverride, String reason);

    QualificationPreview qualificationPreview(Long tournamentId, Long first, Long second, Long matchId);

    MatchState changeMatchCourt(Long matchId, int newCourtNumber);

    MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId);

    MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId, boolean approvedOverride, String overrideReason);

    boolean isQualificationDone(Long tournamentId);

    int importFromRegistrations(Long tournamentId);
}
