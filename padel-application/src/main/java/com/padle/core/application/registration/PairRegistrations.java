package com.padle.core.application.registration;

import com.padle.core.application.registration.TournamentRegistrations.View;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Хранение парных заявок в транзакции вызывающего сценария. */
public interface PairRegistrations {
    Optional<PairRegistration> find(long id);

    Optional<PairRegistration> lock(long id);

    Optional<PairRegistration> forPlayer(long tournamentId, long playerId);

    Optional<PairRegistration> activeForPlayer(long tournamentId, long playerId);

    List<PairRegistration> roster(long tournamentId);

    List<PairRegistration> orderedRoster(long tournamentId);

    List<PairRegistration> reservePairs(long tournamentId);

    List<PairRegistration> confirmedInPositionOrder(long tournamentId);

    List<PairRegistration> activeDoublesForPlayer(long playerId);

    void setStatus(long registrationId, RegistrationStatus status);

    void setPosition(long registrationId, int position);

    void setWaitlistPosition(long registrationId, int position);

    /** Синхронизирует места с хранилищем перед подсчётом слотов и после присвоения позиций. */
    void flushChanges();

    List<View> lookingForPartner(long tournamentId);

    Optional<PairRegistration> byInvitation(String token);

    Optional<Long> tournamentForInvitation(String token);

    Optional<PairRegistration> byReserveLink(String token);

    Optional<Long> tournamentForReserveLink(String token);

    PairRegistration save(PairRegistration row);

    PairRegistration saveOrReactivate(PairRegistration row);

    /** Сохраняет одиночную заявку, очищая отметки отмены, присутствия и отправленных напоминаний. */
    PairRegistration saveSolo(PairRegistration row);

    void savePair(PairRegistration first, PairRegistration second);

    void returnPairToWaitlist(List<Long> registrationIds, int position, LocalDateTime queuedAt);

    void admitPair(List<Long> registrationIds, int position);

    void setTerms(List<Long> registrationIds, PairRegistration.Terms terms);

    void setBooker(List<Long> registrationIds, UUID bookingId, long playerId);

    void setPlayerAttendance(long registrationId, boolean attended, boolean participationConfirmed);

    void setGuestAttendance(long registrationId, boolean attended);
}
