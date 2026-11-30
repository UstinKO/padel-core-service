package com.padle.core.application.conduct.history;

import com.padle.core.application.tournament.TournamentType;

import java.util.List;
import java.util.Optional;

/** Снимки игрового состояния и блокировки внутри транзакции проведения. */
public interface ConductSnapshots {
    Optional<TournamentType> lockTournament(long tournamentId);
    Optional<Target> findTarget(ConductSubject subject, long id);
    Target position(long tournamentId, TournamentType type);
    TournamentType type(long tournamentId);
    boolean cancelled(long tournamentId);

    void flushPendingChanges();
    String capture(long tournamentId, TournamentType type);
    void keepTeamDetails(long tournamentId);
    void lockRegistrations(long tournamentId);
    String registrations(long tournamentId);
    boolean registrationsChanged(long tournamentId, String recordedRegistrations);
    List<RegistrationDifference> registrationDifferences(long tournamentId, String recordedRegistrations);
    boolean activeRosterChanged(long tournamentId, TournamentType type, String recordedSnapshot);

    /** Восстанавливает канонический снимок и сбрасывает кэш управляемых сущностей. */
    void restore(long tournamentId, TournamentType type, String recordedSnapshot);

    record Target(long tournamentId, Integer roundNumber, Integer courtNumber, String stage) {}
    record RegistrationDifference(long registrationId, String playerName, String oldStatus, String currentStatus) {}
}
