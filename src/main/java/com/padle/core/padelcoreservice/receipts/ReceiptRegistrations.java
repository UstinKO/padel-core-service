package com.padle.core.padelcoreservice.receipts;

import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceiptRegistrations {
    private final ReceiptStorage storage;
    private final PlayerTelegramAccess access;
    private final ReceiptProperties properties;

    public boolean enabled() { return properties.enabled(); }

    public List<Registration> choices(long playerId) {
        if (!allowsPlayer(playerId)) {
            return List.of();
        }
        return storage.choices(playerId).stream().filter(this::eligible).toList();
    }

    public Registration require(long id, long playerId, long version) {
        return storage.registration(id).filter(this::eligible)
                .filter(row -> row.playerId() == playerId)
                .filter(row -> row.version() == version)
                .orElseThrow(ReceiptRegistrations::unavailable);
    }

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

    public static AccountException unavailable() {
        return new AccountException(HttpStatus.CONFLICT, "RECEIPT_UNAVAILABLE");
    }
}
