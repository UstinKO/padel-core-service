package com.padle.core.padelcoreservice.results;

import com.padle.core.application.publication.TournamentSocialPackages;
import com.padle.core.application.publication.TournamentSocialPackages.Content;
import com.padle.core.application.publication.TournamentSocialPackages.Format;
import com.padle.core.application.publication.TournamentSocialPackages.Slot;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties={"spring.mail.username=test@example.test","spring.mail.password=test","recaptcha.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test","spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test","recaptcha.secret-key=test","app.scheduling.enabled=false","telegram.enabled=false",
        "telegram.players.automatic-enabled=false","app.analytics.meta.enabled=false","app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class TournamentSocialPackagesIntegrationTest {
    @Autowired TournamentSocialPackages packages;
    @Autowired ResultExportFixtures fixtures;

    @Test
    void replacesAllFieldsOnlyForTheCurrentVersion() {
        long id = fixtures.emptyEvent("OPEN", fixtures.account(OwnerRole.ORGANIZER, "local-test")).getId();
        var playoff = new Content(Format.TEAM_PLAYOFF, "Campeones", "Финалисты",
                new byte[]{1, 2}, new byte[]{3, 4}, new byte[]{5, 6});
        var general = new Content(Format.GENERAL, "Evento", "Событие", new byte[]{7, 8}, null, null);

        assertThat(packages.findMetadata(id)).isEmpty();
        assertThat(packages.save(id, 1, "Segundo", general)).isEmpty();
        var first = packages.save(id, 0, "Primero", playoff).orElseThrow();
        assertThat(first.version()).isEqualTo(1);
        assertThat(first.savedAt()).isNotNull();
        assertThat(first.hasFinalist()).isTrue();
        assertThat(first.hasBracket()).isTrue();
        assertThat(packages.save(id, 0, "Segundo", general)).isEmpty();
        assertThat(packages.findMetadata(id)).contains(first);
        for (var slot : Slot.values()) {
            var card = packages.findCard(id, 1, slot).orElseThrow();
            assertThat(card.format()).isEqualTo(Format.TEAM_PLAYOFF);
            assertThat(card.bytes()).isEqualTo(playoff.card(slot));
        }
        assertThat(packages.findContent(id, 1).orElseThrow()).usingRecursiveComparison().isEqualTo(playoff);

        var second = packages.save(id, 1, "Segundo", general).orElseThrow();
        assertThat(second.version()).isEqualTo(2);
        assertThat(second.savedBy()).isEqualTo("Segundo");
        assertThat(second.hasFinalist()).isFalse();
        assertThat(second.hasBracket()).isFalse();
        assertThat(packages.save(id, 1, "Primero", playoff)).isEmpty();
        assertThat(packages.findMetadata(id)).contains(second);
        assertThat(packages.findCard(id, 1, Slot.PRIMARY)).isEmpty();
        assertThat(packages.findContent(id, 1)).isEmpty();
        assertThat(packages.findCard(id, 2, Slot.FINALIST)).isEmpty();
        assertThat(packages.findCard(id, 2, Slot.BRACKET)).isEmpty();
        assertThat(packages.findContent(id, 2).orElseThrow()).usingRecursiveComparison().isEqualTo(general);
    }
}
