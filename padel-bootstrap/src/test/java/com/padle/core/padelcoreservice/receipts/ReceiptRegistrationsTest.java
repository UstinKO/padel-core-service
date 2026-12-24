package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReceiptRegistrationsTest {
    private final ReceiptStorage storage = mock(ReceiptStorage.class);
    private final PlayerTelegramAccess access = new PlayerTelegramAccess(new PlayerTelegramProperties(
            true, "FixtureBot", false, 24, 3, null, null, false, "fixture-token", false, null, null));
    private final ReceiptRegistrations scope = new ReceiptRegistrations(storage, access,
            new ReceiptProperties(true, true, 42L, 10L));

    private Registration row(long player, long tournament, long version, RegistrationStatus status, TournamentStatus tournamentStatus) {
        return row(player, tournament, version, status, tournamentStatus, LocalDateTime.now());
    }

    private Registration row(long player, long tournament, long version, RegistrationStatus status,
                             TournamentStatus tournamentStatus, LocalDateTime start) {
        return new Registration(100, version, player, tournament, "Event", start, true, false,
                true, status, true, tournamentStatus, "UTC", 120, null);
    }

    @Test void rejectsForeignPlayersEventsAndOldCancellationCycles() {
        var row = row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO);
        when(storage.registration(100)).thenReturn(Optional.of(row));
        assertThat(scope.require(100, 42, 2)).isEqualTo(row);
        assertThatThrownBy(() -> scope.require(100, 43, 2)).isInstanceOf(AccountOperationRejected.class);
        assertThatThrownBy(() -> scope.require(100, 42, 1)).isInstanceOf(AccountOperationRejected.class);
        when(storage.registration(100)).thenReturn(Optional.of(row(42, 11, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO)));
        assertThatThrownBy(() -> scope.require(100, 42, 2)).isInstanceOf(AccountOperationRejected.class);
    }

    @Test void choicesExcludeCancelledDraftAndOutsidePilot() {
        var good = row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO);
        when(storage.choices(42)).thenReturn(List.of(good,
                row(42, 10, 2, RegistrationStatus.CANCELLED, TournamentStatus.FINALIZADO),
                row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.BORRADOR),
                row(42, 11, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO)));
        assertThat(scope.choices(42)).containsExactly(good);
        assertThat(scope.choices(43)).isEmpty();
        verify(storage, never()).choices(43);
    }

    @Test void lockRequiresTheSameEventAndVersion() {
        var good = row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO);
        when(storage.lockRegistration(10, 100)).thenReturn(Optional.of(good));
        assertThat(scope.lock(10, 100, 42, 2)).isEqualTo(good);
        assertThatThrownBy(() -> scope.lock(10, 100, 42, 1)).isInstanceOf(AccountOperationRejected.class);
    }

    @Test void closedWindowBlocksNewUploadsButAllowsReview() {
        var expired = row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO,
                LocalDateTime.now().minusDays(2));
        when(storage.choices(42)).thenReturn(List.of(expired));
        when(storage.registration(100)).thenReturn(Optional.of(expired));
        when(storage.lockRegistration(10, 100)).thenReturn(Optional.of(expired));
        assertThat(scope.choices(42)).isEmpty();
        assertThatThrownBy(() -> scope.requireUpload(100, 42, 2))
                .isInstanceOf(AccountOperationRejected.class).hasMessage("RECEIPT_WINDOW_CLOSED");
        assertThatThrownBy(() -> scope.lockUpload(10, 100, 42, 2))
                .isInstanceOf(AccountOperationRejected.class).hasMessage("RECEIPT_WINDOW_CLOSED");
        assertThat(scope.require(100, 42, 2)).isEqualTo(expired);
        assertThat(scope.lock(10, 100, 42, 2)).isEqualTo(expired);
    }

    @Test void flagAndIncompletePilotStayClosed() {
        for (var properties : List.of(new ReceiptProperties(false, true, 42L, 10L),
                new ReceiptProperties(true, true, null, null), new ReceiptProperties(true, true, 42L, null),
                new ReceiptProperties(true, true, null, 10L), new ReceiptProperties(true, true, 0L, 10L),
                new ReceiptProperties(true, true, 42L, -1L))) {
            var limited = new ReceiptRegistrations(storage, access, properties);
            when(storage.choices(42)).thenReturn(List.of(row(42, 10, 2, RegistrationStatus.CONFIRMED, TournamentStatus.FINALIZADO)));
            assertThat(limited.choices(42)).isEmpty();
        }
    }
}
