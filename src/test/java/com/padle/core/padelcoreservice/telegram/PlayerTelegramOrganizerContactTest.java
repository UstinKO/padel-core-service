package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlayerTelegramOrganizerContactTest {
    private final PlayerTelegramStore store = mock(PlayerTelegramStore.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final PlayerTelegramProperties properties = new PlayerTelegramProperties(true, "FixtureBot", false,
            24, 3, 1L, 123L, false, "fixture", false, null, null);
    private final PlayerTelegramOrganizerContact contact = new PlayerTelegramOrganizerContact(properties, store, players);

    private PlayerPadel organizer(String username) {
        var player = PlayerPadel.builder().id(42L).activo(true).email("fixture@example.test")
                .telegramUsername(username).build();
        when(store.byUser(123L)).thenReturn(Optional.of(new TelegramModels.Connection(42L, 123L, 123L, true)));
        when(players.findById(42L)).thenReturn(Optional.of(player));
        return player;
    }

    @Test void usesConfiguredPersonalConnectionAndCurrentProfileUsername() {
        organizer(" @fixture_organizer ");
        assertThat(contact.url()).contains("https://t.me/fixture_organizer");
        verify(store).byUser(123L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "https://example.test", "@foo/bar", "@foo?start=bad", "@12345", "@@fixture"})
    void rejectsInvalidContactInsteadOfPublishingArbitraryLink(String username) {
        organizer(username.equals("short") ? "abc" : username);
        assertThat(contact.url()).isEmpty();
    }

    @Test void disabledGroupGuestAndInactiveConnectionsDoNotProvideContact() {
        var player = organizer("fixture_organizer");
        player.setActivo(false);
        assertThat(contact.url()).isEmpty();
        player.setActivo(true);
        player.setEmail("fixture@1padel.guest");
        assertThat(contact.url()).isEmpty();
        player.setEmail("fixture@example.test");
        when(store.byUser(123L)).thenReturn(Optional.of(new TelegramModels.Connection(42L, 123L, -123L, true)));
        assertThat(contact.url()).isEmpty();
        when(store.byUser(123L)).thenReturn(Optional.of(new TelegramModels.Connection(42L, 123L, 123L, false)));
        assertThat(contact.url()).isEmpty();
    }
}
