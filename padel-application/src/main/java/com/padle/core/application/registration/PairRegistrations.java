package com.padle.core.application.registration;

import com.padle.core.application.registration.TournamentRegistrations.View;

import java.util.List;
import java.util.Optional;

/** Хранение парных заявок в транзакции вызывающего сценария. */
public interface PairRegistrations {
    Optional<PairRegistration> find(long id);

    Optional<PairRegistration> forPlayer(long tournamentId, long playerId);

    List<PairRegistration> roster(long tournamentId);

    List<PairRegistration> orderedRoster(long tournamentId);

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
}
