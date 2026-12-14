package com.padle.core.persistence.tournament;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import com.padle.core.persistence.identity.PlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

@Repository
@RequiredArgsConstructor
public class JpaTournamentRegistrations implements TournamentRegistrations {
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final PlayerRepository players;
    private final RegistrationSnapshotMapper mapper;
    private final PlayerProfileMapper profileMapper;

    @Override
    public Optional<View> find(long id) {
        return registrations.findById(id).map(mapper::toView);
    }

    @Override
    public Optional<View> forPlayer(long tournamentId, long playerId) {
        return registrations.findByTournamentIdAndPlayerId(tournamentId, playerId).map(mapper::toView);
    }

    @Override
    public List<View> orderedRoster(long tournamentId) {
        return registrations.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId).stream()
                .map(mapper::toView).toList();
    }

    @Override
    public List<RegistrationPairPositions.Entry> orderedPairPositions(long tournamentId) {
        return registrations.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId).stream()
                .map(RegistrationSnapshotMapper::pairPosition).toList();
    }

    @Override
    public List<View> roster(long tournamentId) {
        return registrations.findByTournamentId(tournamentId).stream().map(mapper::toView).toList();
    }

    @Override
    public List<Profile> confirmedPlayers(long tournamentId) {
        return registrations.findByTournamentIdAndStatus(tournamentId, RegistrationStatus.CONFIRMED)
                .stream().map(row -> profileMapper.toProfile(row.getPlayer())).toList();
    }

    @Override
    public List<View> activeForPlayer(long playerId) {
        return registrations.findActiveRegistrationsByPlayerId(playerId).stream().map(mapper::toView).toList();
    }

    @Override
    public boolean hasRegistrationForOwner(long ownerId, long playerId) {
        return registrations.existsByTournamentOwnerIdAndPlayerId(ownerId, playerId);
    }

    @Override
    public long activeCount(long tournamentId) {
        return registrations.countActiveRegistrations(tournamentId);
    }

    @Override
    public int confirmedCount(long tournamentId) {
        return Math.toIntExact(registrations.countByTournamentIdAndStatus(tournamentId, RegistrationStatus.CONFIRMED));
    }

    @Override
    public int nextWaitlistPosition(long tournamentId) {
        return registrations.findMaxWaitlistPosition(tournamentId).orElse(0) + 1;
    }

    @Override
    public List<Long> waitlist(long tournamentId) {
        return registrations.findByTournamentIdAndStatusOrderByWaitlistPositionAsc(tournamentId, RegistrationStatus.WAITLIST)
                .stream().map(TournamentRegistration::getId).toList();
    }

    @Override
    public View register(long tournamentId, long playerId, Placement placement, LocalDateTime at) {
        var row = TournamentRegistration.builder().tournament(tournaments.getReferenceById(tournamentId))
                .player(players.getReferenceById(playerId)).registrationDate(at).isActive(true).build();
        place(row, placement);
        return mapper.toView(registrations.save(row));
    }

    @Override
    public View reactivate(long registrationId, Placement placement, LocalDateTime at) {
        var row = registrations.getReferenceById(registrationId);
        row.setInvitationAttempts(0);
        restoreActivity(row, at);
        place(row, placement);
        return mapper.toView(row);
    }

    @Override
    public void beginReactivation(long registrationId, LocalDateTime at) {
        restoreActivity(registrations.getReferenceById(registrationId), at);
    }

    private void restoreActivity(TournamentRegistration row, LocalDateTime at) {
        row.setIsActive(true);
        row.setRegistrationDate(at);
        row.setCancellationDate(null);
        row.setCancellationReason(null);
        row.setParticipationConfirmed(false);
        row.invalidateActionTokens();
    }

    @Override
    public void place(long registrationId, Placement placement) {
        place(registrations.getReferenceById(registrationId), placement);
    }

    @Override
    public View promote(long registrationId, int position) {
        var row = registrations.getReferenceById(registrationId);
        row.confirm();
        row.setPosition(position);
        return mapper.toView(row);
    }

    @Override
    public void reorderMain(long tournamentId) {
        var confirmed = registrations.findByTournamentIdAndStatusOrderByPositionAsc(tournamentId, RegistrationStatus.CONFIRMED);
        IntStream.range(0, confirmed.size()).forEach(index -> confirmed.get(index).setPosition(index + 1));
    }

    @Override
    public void reorderWaitlist(long tournamentId) {
        var waitlist = registrations.findByTournamentIdAndStatusOrderByWaitlistPositionAsc(tournamentId, RegistrationStatus.WAITLIST);
        IntStream.range(0, waitlist.size()).forEach(index -> waitlist.get(index).setWaitlistPosition(index + 1));
    }

    @Override
    public void setCapacity(long tournamentId, int capacity) {
        tournaments.getReferenceById(tournamentId).setCupoMax(capacity);
    }

    @Override
    public void cancel(long registrationId, long version, LocalDateTime at, String reason) {
        var row = registrations.getReferenceById(registrationId);
        row.setCancellationVersion(version);
        row.cancel(reason);
        row.setCancellationDate(at);
        row.setParticipationConfirmed(false);
    }

    @Override
    public void confirmParticipation(long registrationId) {
        registrations.getReferenceById(registrationId).setParticipationConfirmed(true);
    }

    @Override
    public void setReplacementSearch(long registrationId, boolean enabled) {
        registrations.getReferenceById(registrationId).setReplacementSearch(enabled);
    }

    private void place(TournamentRegistration row, Placement placement) {
        row.setStatus(placement.status());
        row.setPosition(placement.position());
        row.setWaitlistPosition(placement.waitlistPosition());
    }
}
