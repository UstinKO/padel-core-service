package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlayerTelegramOrganizerContactTest {
    private final PlayerTelegramConnections store = mock(PlayerTelegramConnections.class);
    private final PlayerProfiles players = mock(PlayerProfiles.class);
    private final PlayerTelegramProperties properties = new PlayerTelegramProperties(true, "FixtureBot", false,
            24, 3, 1L, 123L, false, "fixture", false, null, null);
    private final PlayerTelegramOrganizerContact contact = new PlayerTelegramOrganizerContact(properties::organizerChatId, store, players);

    private void organizer(String username, boolean active, String email) {
        var profile = new Profile(42L, "Fixture", "Organizer", email, null, username, null, "es",
                false, null, active, true, null, null, null);
        when(store.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, 123L, true)));
        when(players.findById(42L)).thenReturn(Optional.of(profile));
    }

    @Test void usesConfiguredPersonalConnectionAndCurrentProfileUsername() {
        organizer(" @fixture_organizer ", true, "fixture@example.test");
        assertThat(contact.url()).contains("https://t.me/fixture_organizer");
        verify(store).byUser(123L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "https://example.test", "@foo/bar", "@foo?start=bad", "@12345", "@@fixture"})
    void rejectsInvalidContactInsteadOfPublishingArbitraryLink(String username) {
        organizer(username.equals("short") ? "abc" : username, true, "fixture@example.test");
        assertThat(contact.url()).isEmpty();
    }

    @Test void disabledGroupGuestAndInactiveConnectionsDoNotProvideContact() {
        organizer("fixture_organizer", false, "fixture@example.test");
        assertThat(contact.url()).isEmpty();
        organizer("fixture_organizer", true, "fixture@1padel.guest");
        assertThat(contact.url()).isEmpty();
        organizer("fixture_organizer", true, "fixture@example.test");
        when(store.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, -123L, true)));
        assertThat(contact.url()).isEmpty();
        when(store.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, 123L, false)));
        assertThat(contact.url()).isEmpty();
    }
}
