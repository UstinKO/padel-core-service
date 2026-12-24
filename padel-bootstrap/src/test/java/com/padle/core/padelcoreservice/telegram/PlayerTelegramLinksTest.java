package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.TelegramMenuSession;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramLinksTest {
    private final TelegramPlayer player = new TelegramPlayer(42L, "Fixture Player", true, false, Locale.ENGLISH);
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final PlayerTelegramConnections store = mock(PlayerTelegramConnections.class);
    private final PlayerTelegramProperties properties = new PlayerTelegramProperties(true, "OnePadelTestBot", false, 24, 3, null, null, false, "fixture-token", false, null, null);
    private final PlayerTelegramLinks links = new PlayerTelegramLinks(properties, api, store, new PlayerTelegramAccess(properties));

    @Test void linkIsOpaqueExpiresAndDoesNotStoreItsBearerToken() {
        when(api.available()).thenReturn(true);
        var link = links.issue(player, Locale.forLanguageTag("ru"));
        String token = link.url().substring(link.url().indexOf("start=") + 6);
        assertThat(token).matches("[A-Za-z0-9_-]{32}");
        var hash = ArgumentCaptor.forClass(String.class);
        verify(store).token(eq(42L), hash.capture(), eq(link.expiresAt()), eq("ru"));
        assertThat(hash.getValue()).hasSize(64).isNotEqualTo(token).isEqualTo(TelegramMenuSession.hash(token));
        assertThat(link.expiresAt()).isBetween(OffsetDateTime.now().plusMinutes(9), OffsetDateTime.now().plusMinutes(11));
    }

    @Test void groupIdentityAndMalformedPayloadNeverReachBinding() {
        assertThat(links.bind("a".repeat(32), 99, -100)).isEmpty();
        assertThat(links.bind("invalid", 99, 99)).isEmpty();
        verifyNoInteractions(store);
    }

    @Test void absenceOfUsernameDoesNotBlockLinking() {
        when(api.available()).thenReturn(true);
        when(store.bind(anyString(), eq(99L), eq(99L), any())).thenReturn(Optional.of(42L));
        assertThat(links.bind("a".repeat(32), 99, 99)).contains(42L);
    }

    @Test void disabledIntegrationCannotIssueALink() {
        assertThatThrownBy(() -> links.issue(player, Locale.forLanguageTag("ru"))).isInstanceOf(AccountOperationRejected.class);
        verifyNoInteractions(store);
    }

    @Test void preferenceIsSavedForTheAuthenticatedPlayerWithoutRequiringABotToken() {
        when(store.connection(42L)).thenReturn(Optional.empty());
        when(store.preference(42L)).thenReturn(Preference.WHATSAPP);
        var status = links.preference(player, Preference.WHATSAPP);
        verify(store).preference(42L, Preference.WHATSAPP);
        assertThat(status.preference()).isEqualTo(Preference.WHATSAPP);
        assertThat(status.connected()).isFalse();
    }

    @Test void unsupportedLinkLanguageFallsBackToSpanish() {
        when(api.available()).thenReturn(true);
        links.issue(player, Locale.FRENCH);
        verify(store).token(eq(42L), anyString(), any(), eq("es"));
    }
}
