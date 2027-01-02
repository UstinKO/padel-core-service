package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.application.telegram.TelegramParticipationData.Event;
import com.padle.core.application.telegram.TelegramParticipationData.Player;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import org.springframework.http.HttpStatus;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TelegramParticipationPilotTest {
    private final TelegramParticipationData data = mock(TelegramParticipationData.class);
    private final ParticipationRequestStore requests = mock(ParticipationRequestStore.class);
    private final TelegramManagementAccess access = mock(TelegramManagementAccess.class);
    private final TelegramParticipationCoordinator service = new TelegramParticipationCoordinator(data, requests, access,
            mock(PlayerTelegramConnections.class), mock(PlayerTelegramDeliveryStore.class), new PlayerTelegramAccess(new PlayerTelegramProperties(true, "OnePadelTestBot", true, 24, 3,
                    null, null, false, "fixture-token", true, 42L, 10L)), mock(TelegramCampaignWebMapper.class),
                    mock(RegistrationCancellationHistory.class));

    @Test void manualAndAutomaticRequestsCannotTouchAnotherEvent() {
        assertThat(service.prepare(11L)).isEmpty();
        var owner = mock(OwnerAccount.class);
        when(access.rejected(TelegramManagementAccess.Failure.CONFLICT, "TELEGRAM_UNAVAILABLE"))
                .thenReturn(new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE"));
        assertThatThrownBy(() -> service.request(11L, owner)).isInstanceOf(AccountException.class);
        verify(access).assertCanManageTournament(owner, 11L);
        verifyNoInteractions(data, requests);
    }

    @Test void pilotEventWithOtherParticipantsCreatesARequestOnlyForTheTester() {
        var event = new Event(10L, "Fixture", 1L, LocalDateTime.now().plusDays(1), "UTC", true, false,
                TournamentStatus.REGISTRO_ABIERTO, false, false);
        var tester = row(20L, 42L, event);
        var outsider = row(21L, 99L, event);
        when(data.lockEvent(10L)).thenReturn(Optional.of(event));
        when(data.registrations(10L)).thenReturn(List.of(tester, outsider));
        assertThat(service.prepare(10L)).containsExactly(20L);
        verify(requests).open(eq(20L), isNull(), eq(Trigger.ORGANIZER), any());
        verify(requests, never()).open(eq(21L), any(), any(), any());
    }

    private Registration row(long id, long playerId, Event event) {
        return new Registration(id, 0, new Player(playerId, "Fixture", Locale.ENGLISH, true, false), null, true, true, event);
    }
}
