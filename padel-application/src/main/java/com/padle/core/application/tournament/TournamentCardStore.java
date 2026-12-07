package com.padle.core.application.tournament;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface TournamentCardStore {
    Optional<TournamentCard> find(Long id);

    /** Блокировка строки действует до завершения транзакции вызывающего сценария. */
    Optional<TournamentCard> lock(Long id);

    List<TournamentCard> all();

    List<TournamentCard> forClub(Long clubId);

    List<TournamentCard> upcoming(TournamentStatus status);

    List<TournamentCard> withStatus(TournamentStatus status);

    List<TournamentCard> search(Long clubId, GenderFormat gender, String level, TournamentType type,
                                TournamentStatus status);

    List<TournamentCard> activeForHome();

    List<TournamentCard> active();

    List<TournamentCard> activeWithStatuses(List<TournamentStatus> statuses);

    long activeCount();

    long activeCountForClub(Long clubId);

    long activeCountForOwner(Long ownerId);

    long waitlistCount();

    long waitlistCountForClub(Long clubId);

    long waitlistCountForOwner(Long ownerId);

    Set<Long> participantIdsForOwner(Long ownerId);

    List<TournamentCard> recent(int limit);

    List<TournamentCard> recentForClub(Long clubId, int limit);

    List<TournamentCard> recentForOwner(Long ownerId);

    List<TournamentCard> forOwner(Long ownerId);

    TournamentCard create(TournamentCard.Fields fields, Long ownerId);

    long occupiedPairCount(Long tournamentId);

    void update(Long id, TournamentCard.Fields fields);

    TournamentCard changeStatus(Long id, TournamentStatus status);

    void toggleTest(Long id, boolean testTournament);

    void deactivate(Long id);

    void delete(Long id);
}
