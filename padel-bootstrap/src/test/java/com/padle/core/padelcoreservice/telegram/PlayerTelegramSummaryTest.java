package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.TelegramEvents;
import com.padle.core.application.telegram.TelegramOrganizerSummary;
import com.padle.core.application.telegram.TelegramParticipationCoordinator;
import com.padle.core.application.telegram.TelegramParticipationSummary;
import com.padle.core.application.telegram.TelegramParticipationSummary.Recipient;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PlayerTelegramSummaryTest {
    @Test void manualContactsIncludeWhatsappAndExcludeConnectedPlayers() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        var summary = new TelegramOrganizerSummary(mock(PlayerTelegramProperties.class), mock(PlayerTelegramApi.class),
                mock(OwnerAccounts.class), mock(TelegramEvents.class), mock(TelegramParticipationCoordinator.class),
                mock(PlayerTelegramDelivery.class), new PlayerTelegramMessages(source), mock(PlayerTelegramAccess.class));
        String result = summary.format(new TelegramParticipationSummary(42L, "Fixture", List.of(
                new Recipient(1, 1, "Ana", "PENDING", false, "NOT_SENT", Preference.WHATSAPP),
                new Recipient(2, 2, "Beto", "CONFIRMED", true, "SENT", Preference.TELEGRAM),
                new Recipient(3, 3, "Carlos", "PENDING", false, "NOT_SENT", Preference.UNSPECIFIED)), "UTC", List.of()));
        assertThat(result).contains("Подтвердили: 1", "Связаться вручную: Ana (WhatsApp), Carlos");
        assertThat(result.substring(result.indexOf("Связаться вручную:"))).doesNotContain("Beto");
    }
}
