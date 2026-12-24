package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.RegistrationStatus;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.persistence.identity.PlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JpaPairRegistrations implements PairRegistrations {
    private final TournamentRegistrationRepository rows;
    private final TournamentRepository tournaments;
    private final PlayerRepository players;
    private final PairRegistrationMapper pairs;
    private final RegistrationSnapshotMapper snapshots;

    @Override
    public Optional<PairRegistration> find(long id) {
        return rows.findById(id).map(pairs::snapshot);
    }

    @Override
    public Optional<PairRegistration> lock(long id) {
        return rows.lockById(id).map(pairs::snapshot);
    }

    @Override
    public Optional<PairRegistration> forPlayer(long tournamentId, long playerId) {
        return rows.findByTournamentIdAndPlayerId(tournamentId, playerId).map(pairs::snapshot);
    }

    @Override
    public Optional<PairRegistration> activeForPlayer(long tournamentId, long playerId) {
        return rows.findByTournamentIdAndPlayerIdAndIsActiveTrue(tournamentId, playerId).map(pairs::snapshot);
    }

    @Override
    public List<PairRegistration> roster(long tournamentId) {
        return rows.findByTournamentId(tournamentId).stream().map(pairs::snapshot).toList();
    }

    @Override
    public List<PairRegistration> orderedRoster(long tournamentId) {
        return rows.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId)
                .stream().map(pairs::snapshot).toList();
    }

    @Override
    public List<PairRegistration> reservePairs(long tournamentId) {
        return rows.findByTournamentIdAndStatusAndPartnerIsNotNullOrderByWaitlistPositionAsc(tournamentId, RegistrationStatus.WAITLIST)
                .stream().map(pairs::snapshot).toList();
    }

    @Override
    public List<PairRegistration> confirmedInPositionOrder(long tournamentId) {
        return rows.findByTournamentIdAndStatusOrderByPositionAsc(tournamentId, RegistrationStatus.CONFIRMED)
                .stream().map(pairs::snapshot).toList();
    }

    @Override
    public List<PairRegistration> activeDoublesForPlayer(long playerId) {
        return rows.findActiveDoubleRegistrationsByPlayerId(playerId).stream().map(pairs::snapshot).toList();
    }

    @Override
    public void setStatus(long registrationId, RegistrationStatus status) {
        rows.getReferenceById(registrationId).setStatus(status);
    }

    @Override
    public void setPosition(long registrationId, int position) {
        rows.getReferenceById(registrationId).setPosition(position);
    }

    @Override
    public void setWaitlistPosition(long registrationId, int position) {
        rows.getReferenceById(registrationId).setWaitlistPosition(position);
    }

    @Override
    public void flushChanges() {
        rows.flush();
    }

    @Override
    public List<View> lookingForPartner(long tournamentId) {
        return rows.findLookingForPartnerByTournamentId(tournamentId).stream().map(snapshots::toView).toList();
    }

    @Override
    public Optional<PairRegistration> byInvitation(String token) {
        return rows.findByPartnerRegistrationToken(token).map(pairs::snapshot);
    }

    @Override
    public Optional<Long> tournamentForInvitation(String token) {
        return rows.findTournamentIdByPartnerRegistrationToken(token);
    }

    @Override
    public Optional<PairRegistration> byReserveLink(String token) {
        return rows.findByPartnerActionToken(token).map(pairs::snapshot);
    }

    @Override
    public Optional<Long> tournamentForReserveLink(String token) {
        return rows.findTournamentIdByPartnerActionToken(token);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PairRegistration save(PairRegistration source) {
        return pairs.snapshot(rows.save(apply(source)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PairRegistration saveOrReactivate(PairRegistration source) {
        var row = apply(source);
        if (row.getId() == null) {
            rows.findByTournamentIdAndPlayerIdAndIsActiveFalse(row.getTournament().getId(), row.getPlayer().getId())
                    .ifPresent(previous -> restoreIdentity(row, previous));
        }
        return pairs.snapshot(rows.save(row));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PairRegistration saveSolo(PairRegistration source) {
        var row = apply(source);
        row.setCancellationDate(null);
        row.setCancellationReason(null);
        row.setAttended(false);
        row.setPartnerAttended(false);
        row.setParticipationConfirmed(false);
        row.setSoloReminderSent(false);
        row.setFinalReminderSent(false);
        return pairs.snapshot(rows.saveAndFlush(row));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void savePair(PairRegistration first, PairRegistration second) {
        rows.saveAllAndFlush(List.of(apply(first), apply(second)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void returnPairToWaitlist(List<Long> registrationIds, int position, LocalDateTime queuedAt) {
        registrationIds.stream().map(rows::getReferenceById).forEach(row -> {
            row.setQueuedAt(queuedAt);
            row.moveToWaitlist(position);
        });
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void admitPair(List<Long> registrationIds, int position) {
        registrationIds.stream().map(rows::getReferenceById).forEach(row -> row.confirmPairAt(position));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void setTerms(List<Long> registrationIds, PairRegistration.Terms terms) {
        registrationIds.stream().map(rows::getReferenceById).forEach(row -> pairs.applyTerms(terms, row));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void setBooker(List<Long> registrationIds, UUID bookingId, long playerId) {
        registrationIds.stream().map(rows::getReferenceById).forEach(row -> {
            row.setPairBookingId(bookingId);
            row.setPairBookedBy(playerId);
        });
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void setPlayerAttendance(long registrationId, boolean attended, boolean participationConfirmed) {
        var row = rows.getReferenceById(registrationId);
        row.setAttended(attended);
        row.setParticipationConfirmed(participationConfirmed);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void setGuestAttendance(long registrationId, boolean attended) {
        rows.getReferenceById(registrationId).setPartnerAttended(attended);
    }

    private TournamentRegistration apply(PairRegistration source) {
        var row = Optional.ofNullable(source.getId()).map(rows::getReferenceById)
                .orElseGet(() -> TournamentRegistration.builder()
                        .tournament(tournaments.getReferenceById(source.getTournament().id()))
                        .player(players.getReferenceById(source.getPlayer().id()))
                        .build());
        var partner = Optional.ofNullable(source.getPartner()).map(Profile::id).map(players::getReferenceById);
        row.setPartner(partner.isEmpty() ? null : partner.orElseThrow());
        pairs.apply(source, row);
        return row;
    }

    private static void restoreIdentity(TournamentRegistration row, TournamentRegistration previous) {
        row.setId(previous.getId());
        row.setPayments(previous.getPayments());
        row.setCancellationVersion(previous.getCancellationVersion());
        if (row.getRegistrationDate() == null) {
            row.setRegistrationDate(LocalDateTime.now());
        }
    }

}
