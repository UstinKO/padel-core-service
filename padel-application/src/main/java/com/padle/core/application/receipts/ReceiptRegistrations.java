package com.padle.core.application.receipts;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceiptRegistrations implements ReceiptReview.RegistrationCycle {
    private final ReceiptStorage storage;
    private final PlayerTelegramAccess access;
    public interface Settings {
        boolean enabled();
        boolean pilotEnabled();
        Long pilotPlayerId();
        Long pilotTournamentId();
    }

    private final Settings properties;

    public boolean enabled() { return properties.enabled(); }

    public List<Registration> choices(long playerId) {
        if (!allowsPlayer(playerId)) {
            return List.of();
        }
        var now = Instant.now();
        return storage.choices(playerId).stream().filter(this::eligible)
                .filter(row -> isOpen(row, now)).toList();
    }

    public boolean canUpload(RegistrationRef registration, long playerId) {
        if (registration.playerId() != playerId || !allows(playerId, registration.tournamentId())) {
            return false;
        }
        var now = Instant.now();
        return storage.registration(registration.id()).filter(this::eligible)
                .filter(row -> row.playerId() == playerId && row.version() == registration.version()
                        && row.tournamentId() == registration.tournamentId())
                .filter(row -> isOpen(row, now)).isPresent();
    }

    public Registration requireUpload(long id, long playerId, long version) {
        return requireOpen(require(id, playerId, version));
    }

    @Transactional
    public Registration lockUpload(long tournamentId, long id, long playerId, long version) {
        return requireOpen(lock(tournamentId, id, playerId, version));
    }

    private Registration requireOpen(Registration row) {
        if (Instant.now().isAfter(deadline(row).orElseThrow(ReceiptRegistrations::unavailable))) {
            throw new AccountOperationRejected("RECEIPT_WINDOW_CLOSED");
        }
        return row;
    }

    private static boolean isOpen(Registration row, Instant now) {
        return ReceiptWindow.isOpen(row.start(), row.timeZone(), row.durationMinutes(), row.duration(), now);
    }

    private static Optional<Instant> deadline(Registration row) {
        return ReceiptWindow.deadline(row.start(), row.timeZone(), row.durationMinutes(), row.duration());
    }

    @Override
    public Registration require(long id, long playerId, long version) {
        return storage.registration(id).filter(this::eligible)
                .filter(row -> row.playerId() == playerId)
                .filter(row -> row.version() == version)
                .orElseThrow(ReceiptRegistrations::unavailable);
    }

    @Override
    @Transactional
    public Registration lock(long tournamentId, long id, long playerId, long version) {
        return storage.lockRegistration(tournamentId, id).filter(this::eligible)
                .filter(row -> row.tournamentId() == tournamentId && row.playerId() == playerId)
                .filter(row -> row.version() == version)
                .orElseThrow(ReceiptRegistrations::unavailable);
    }

    private boolean eligible(Registration row) {
        return allows(row.playerId(), row.tournamentId())
                && row.playerActive() && !row.guest() && row.active()
                && (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PAIR_REGISTERED)
                && row.tournamentActive()
                && row.tournamentStatus() != TournamentStatus.BORRADOR && row.tournamentStatus() != TournamentStatus.CANCELADO;
    }

    public boolean allows(long playerId, Long tournamentId) {
        return allowsPlayer(playerId) && access.allowsEvent(tournamentId)
                && (!properties.pilotEnabled() || Objects.equals(properties.pilotTournamentId(), tournamentId));
    }

    private boolean allowsPlayer(long playerId) {
        return enabled() && access.allowsPlayer(playerId)
                && (!properties.pilotEnabled() || Objects.equals(properties.pilotPlayerId(), playerId));
    }

    public static AccountOperationRejected unavailable() {
        return new AccountOperationRejected("RECEIPT_UNAVAILABLE");
    }
}
