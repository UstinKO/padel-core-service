package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.*;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaTeamPlayoffWrites implements TeamPlayoffWrites {
    private final TournamentRepository tournaments;
    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;
    private final AmericanoTeamRepository teams;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final TeamPlayoffWriteMapper writeMapper;
    private final TeamPlayoffReadMapper readMapper;

    @Override
    public Optional<EventState> tournament(long tournamentId) {
        return tournaments.findById(tournamentId).map(EventState.class::cast);
    }

    @Override
    public Optional<EventState> lockTournament(long tournamentId) {
        return tournaments.lockById(tournamentId).map(EventState.class::cast);
    }

    @Override
    public void saveTournament(EventState event) {
        tournaments.save((Tournament) event);
    }

    @Override
    public Optional<Participant> participant(long playerId) {
        return players.findById(playerId).map(Participant.class::cast);
    }

    @Override
    public Optional<RegistrationState> registration(long registrationId) {
        return registrations.findById(registrationId).map(RegistrationState.class::cast);
    }

    @Override
    public Optional<RegistrationState> registration(long tournamentId, long playerId) {
        return registrations.findByTournamentIdAndPlayerId(tournamentId, playerId).map(RegistrationState.class::cast);
    }

    @Override
    public List<RegistrationState> orderedRegistrations(long tournamentId) {
        return new ArrayList<>(registrations.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId));
    }

    @Override
    public long confirmedPairs(long tournamentId) {
        return registrations.countConfirmedPairs(tournamentId);
    }

    @Override
    public long registrationGroup(RegistrationState registration) {
        return RegistrationSnapshotMapper.pairPosition((TournamentRegistration) registration).groupId();
    }

    @Override
    public RegistrationState saveConfirmedMember(PairMember member, Optional<RegistrationState> previous) {
        var partner = (PlayerPadel) member.partner();
        var registration = TournamentRegistration.builder().tournament((Tournament) member.tournament())
                .player((PlayerPadel) member.player()).partner(partner)
                .registrationDate(member.bookedAt()).queuedAt(member.bookedAt())
                .isActive(true).isDoubleRegistration(true).mainPlayerId(member.mainPlayerId())
                .pairBookingId(member.pairBookingId()).position(member.position()).status(RegistrationStatus.CONFIRMED)
                .partnerFirstName(partner.getNombre()).partnerLastName(partner.getApellido())
                .partnerPhone(partner.getTelefono()).partnerEmail(partner.getEmail())
                .partnerTelegram(partner.getTelegramUsername()).build();
        previous.map(TournamentRegistration.class::cast).ifPresent(row -> {
            registration.setId(row.getId());
            registration.setPayments(row.getPayments());
            registration.setCancellationVersion(row.getCancellationVersion());
        });
        return registrations.save(registration);
    }

    @Override
    public Optional<TeamState> team(long teamId) {
        return teams.findById(teamId).map(TeamState.class::cast);
    }

    @Override
    public List<TeamState> teams(long tournamentId) {
        return new ArrayList<>(teams.findByTournamentId(tournamentId));
    }

    @Override
    public List<TeamState> teams(long tournamentId, AmericanoPlayerStatus status) {
        return new ArrayList<>(teams.findByTournamentIdAndStatus(tournamentId, status));
    }

    @Override
    public List<TeamState> rankedTeams(long tournamentId) {
        return new ArrayList<>(teams.findPlayoffRankingByTournamentId(tournamentId));
    }

    @Override
    public Optional<Integer> maxTeamNumber(long tournamentId) {
        return teams.findMaxTeamNumber(tournamentId);
    }

    @Override
    public boolean hasCaptain(long tournamentId, long playerId) {
        return teams.existsByTournamentIdAndPlayer1Id(tournamentId, playerId);
    }

    @Override
    public boolean hasPartner(long tournamentId, long playerId) {
        return teams.existsByTournamentIdAndPlayer2Id(tournamentId, playerId);
    }

    @Override
    public boolean hasTeamNumber(long tournamentId, int number) {
        return teams.existsByTournamentIdAndTeamNumber(tournamentId, number);
    }

    @Override
    public TeamState createTeam(TeamDraft draft) {
        return writeMapper.team(draft);
    }

    @Override
    public TeamState saveTeam(TeamState team) {
        return teams.save((AmericanoTeam) team);
    }

    @Override
    public void deleteTeam(TeamState team) {
        teams.delete((AmericanoTeam) team);
    }

    @Override
    public TeamPlayoffReads.Team teamView(TeamState team) {
        return readMapper.team((AmericanoTeam) team);
    }

    @Override
    public Optional<RoundState> round(long roundId) {
        return rounds.findById(roundId).map(RoundState.class::cast);
    }

    @Override
    public List<RoundState> rounds(long tournamentId, TournamentPhase phase) {
        return new ArrayList<>(rounds.findByTournamentIdAndPhase(tournamentId, phase));
    }

    @Override
    public boolean hasCircleRounds(long tournamentId) {
        return rounds.existsByTournamentIdAndPhaseIsNull(tournamentId);
    }

    @Override
    public Optional<Integer> maxRoundNumber(long tournamentId) {
        return rounds.findMaxRoundNumber(tournamentId);
    }

    @Override
    public RoundState createRound(RoundDraft draft) {
        return writeMapper.round(draft);
    }

    @Override
    public RoundState saveRound(RoundState round) {
        return rounds.save((AmericanoRound) round);
    }

    @Override
    public void deleteRounds(List<RoundState> input) {
        rounds.deleteAll(input.stream().map(AmericanoRound.class::cast).toList());
    }

    @Override
    public Optional<MatchState> match(long matchId) {
        return matches.findById(matchId).map(MatchState.class::cast);
    }

    @Override
    public List<MatchState> matches(long tournamentId) {
        return new ArrayList<>(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId));
    }

    @Override
    public List<MatchState> matchesInRound(long roundId) {
        return new ArrayList<>(matches.findByRoundId(roundId));
    }

    @Override
    public List<MatchState> matchesInPhase(long tournamentId, TournamentPhase phase) {
        return new ArrayList<>(matches.findByTournamentIdAndPhase(tournamentId, phase));
    }

    @Override
    public List<MatchState> matchesInStage(long tournamentId, PlayoffStage stage) {
        return new ArrayList<>(matches.findByTournamentIdAndPlayoffStage(tournamentId, stage));
    }

    @Override
    public long matchCount(long roundId) {
        return matches.countByRoundId(roundId);
    }

    @Override
    public int completedMatchCount(long roundId) {
        return matches.countCompletedMatchesInRound(roundId);
    }

    @Override
    public MatchState createMatch(MatchDraft draft) {
        return writeMapper.match(draft);
    }

    @Override
    public MatchState saveMatch(MatchState match) {
        return matches.save((AmericanoMatch) match);
    }

    @Override
    public List<MatchState> saveMatches(List<MatchState> input) {
        return new ArrayList<>(matches.saveAll(input.stream().map(AmericanoMatch.class::cast).toList()));
    }

    @Override
    public void deleteMatch(MatchState match) {
        matches.delete((AmericanoMatch) match);
    }

    @Override
    public void deleteMatches(List<MatchState> input) {
        matches.deleteAll(input.stream().map(AmericanoMatch.class::cast).toList());
    }

    @Override
    public TeamPlayoffReads.Match matchView(MatchState match) {
        var first = Optional.ofNullable(match.getTeam1Id()).flatMap(teams::findById).map(readMapper::slot);
        var second = Optional.ofNullable(match.getTeam2Id()).flatMap(teams::findById).map(readMapper::slot);
        return readMapper.match((AmericanoMatch) match, first.orElse(null), second.orElse(null));
    }
}
