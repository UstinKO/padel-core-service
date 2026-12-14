package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles.Profile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Снимки состава и операции записи в транзакции вызывающего сценария. */
public interface TournamentRegistrations {
    Optional<View> find(long id);

    Optional<View> forPlayer(long tournamentId, long playerId);

    List<View> orderedRoster(long tournamentId);

    List<RegistrationPairPositions.Entry> orderedPairPositions(long tournamentId);

    List<View> roster(long tournamentId);

    List<Profile> confirmedPlayers(long tournamentId);

    List<View> activeForPlayer(long playerId);

    boolean hasRegistrationForOwner(long ownerId, long playerId);

    long activeCount(long tournamentId);

    int confirmedCount(long tournamentId);

    int nextWaitlistPosition(long tournamentId);

    List<Long> waitlist(long tournamentId);

    View register(long tournamentId, long playerId, Placement placement, LocalDateTime at);

    View reactivate(long registrationId, Placement placement, LocalDateTime at);

    /** Восстанавливает активность до подсчёта места и сохраняет число приглашений. */
    void beginReactivation(long registrationId, LocalDateTime at);

    void place(long registrationId, Placement placement);

    View promote(long registrationId, int position);

    void reorderMain(long tournamentId);

    void reorderWaitlist(long tournamentId);

    void setCapacity(long tournamentId, int capacity);

    void cancel(long registrationId, long version, LocalDateTime at, String reason);

    void confirmParticipation(long registrationId);

    void setReplacementSearch(long registrationId, boolean enabled);

    record Placement(RegistrationStatus status, Integer position, Integer waitlistPosition) {
        public static Placement confirmed(int position) {
            return new Placement(RegistrationStatus.CONFIRMED, position, null);
        }

        public static Placement waiting(int position) {
            return new Placement(RegistrationStatus.WAITLIST, null, position);
        }
    }

    record View(Long id, Long tournamentId, String tournamentNombre, Boolean mostrarNivel,
                Profile player, Profile partner, Boolean isActive, RegistrationStatus status,
                LocalDateTime registrationDate, Integer position, Integer waitlistPosition,
                Long cancellationVersion, LocalDateTime cancellationDate, String cancellationReason,
                Boolean notifiedAboutVacancy, Boolean isDoubleRegistration, Long mainPlayerId,
                UUID pairBookingId, Long pairBookedBy, String partnerFirstName, String partnerLastName,
                String partnerPhone, String partnerEmail, String partnerTelegram, String partnerRegistrationToken,
                LocalDateTime partnerTokenExpiry, Boolean shareContacts, boolean pairableSolo,
                boolean needsReplacementInMain) {
        public RegistrationPairPositions.Entry pairPosition() {
            return new RegistrationPairPositions.Entry(player.id(), mainPlayerId, status);
        }
    }
}
