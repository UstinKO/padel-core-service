package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.*;

import java.util.List;
import java.util.Optional;

public interface TeamPlayoffWrites {
    Optional<EventState> tournament(long tournamentId);
    Optional<EventState> lockTournament(long tournamentId);
    void saveTournament(EventState event);
    Optional<Participant> participant(long playerId);

    Optional<RegistrationState> registration(long registrationId);
    Optional<RegistrationState> registration(long tournamentId, long playerId);
    List<RegistrationState> orderedRegistrations(long tournamentId);
    long confirmedPairs(long tournamentId);
    long registrationGroup(RegistrationState registration);
    RegistrationState saveConfirmedMember(PairMember member, Optional<RegistrationState> previous);

    Optional<TeamState> team(long teamId);
    List<TeamState> teams(long tournamentId);
    List<TeamState> teams(long tournamentId, AmericanoPlayerStatus status);
    List<TeamState> rankedTeams(long tournamentId);
    Optional<Integer> maxTeamNumber(long tournamentId);
    boolean hasCaptain(long tournamentId, long playerId);
    boolean hasPartner(long tournamentId, long playerId);
    boolean hasTeamNumber(long tournamentId, int number);
    TeamState createTeam(TeamDraft draft);
    TeamState saveTeam(TeamState team);
    void deleteTeam(TeamState team);
    TeamPlayoffReads.Team teamView(TeamState team);

    Optional<RoundState> round(long roundId);
    List<RoundState> rounds(long tournamentId, TournamentPhase phase);
    boolean hasCircleRounds(long tournamentId);
    Optional<Integer> maxRoundNumber(long tournamentId);
    RoundState createRound(RoundDraft draft);
    RoundState saveRound(RoundState round);
    void deleteRounds(List<RoundState> rounds);

    Optional<MatchState> match(long matchId);
    List<MatchState> matches(long tournamentId);
    List<MatchState> matchesInRound(long roundId);
    List<MatchState> matchesInPhase(long tournamentId, TournamentPhase phase);
    List<MatchState> matchesInStage(long tournamentId, PlayoffStage stage);
    long matchCount(long roundId);
    int completedMatchCount(long roundId);
    MatchState createMatch(MatchDraft draft);
    MatchState saveMatch(MatchState match);
    List<MatchState> saveMatches(List<MatchState> matches);
    void deleteMatch(MatchState match);
    void deleteMatches(List<MatchState> matches);
    TeamPlayoffReads.Match matchView(MatchState match);
}
