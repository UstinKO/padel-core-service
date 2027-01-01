package com.padle.core.padelcoreservice.vouchers;

import com.padle.core.application.vouchers.VoucherLog;
import com.padle.core.application.vouchers.VoucherService;
import com.padle.core.application.vouchers.VoucherStore;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.results.ResultExportFixtures;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipInputStream;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.scheduling.enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "prizes.delivery.telegram-enabled=false", "prizes.delivery.reminders-enabled=false",
        "prizes.delivery.email-enabled=false", "spring.mail.username=", "spring.mail.password=",
        "app.analytics.meta.enabled=false", "recaptcha.enabled=false", "app.auth.google-enabled=false",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
@AutoConfigureMockMvc
@Transactional
class VoucherAdminIntegrationTest {
    @Autowired ResultExportFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entities;
    @Autowired VoucherLog log;
    @Autowired VoucherService vouchers;
    @MockitoBean VoucherStore.Templates templates;

    private Owner owner;
    private String url;
    private long id;

    private ResultExportFixtures.Sample prepare(String kind) {
        owner = fixtures.account(OwnerRole.ORGANIZER, "Voucher-qa-2173!");
        var sample = fixtures.sample(kind, owner);
        id = sample.event().getId();
        url = "/admin/tournaments/" + id + "/vouchers";
        when(templates.enabled(owner.getId())).thenReturn(true);
        return sample;
    }

    private <T> T submit(String path, Object body, Class<T> type) throws Exception {
        var response = mvc.perform(post(url + path).with(user(owner)).with(csrf())
                        .contentType("application/json").accept("application/json").content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse();
        return json.readValue(response.getContentAsByteArray(), type);
    }

    private byte[] download(String path) throws Exception {
        return mvc.perform(get(url + path).with(user(owner))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsByteArray();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLAYOFF", "POINTS", "SETS"})
    void awardsTheTwoPlayersOnTheRightOfTheFinalAndReplacesOnlyOneVoucher(String kind) throws Exception {
        var players = prepare(kind).players();
        var draft = new Draft(new Prize(Kind.VOUCHER, Basis.TEAM, new BigDecimal("250000"), ""),
                new Prize(Kind.VOUCHER, Basis.TEAM, new BigDecimal("150000"), ""),
                vouchers.context(id).expires(), List.of("es", "ru", "en", "es"));
        var review = submit("/preview", draft, VoucherService.Review.class);
        assertThat(review.preview().total()).isEqualByComparingTo("400000");
        assertThat(review.preview().lines()).extracting(line -> line.winner().playerId())
                .containsExactly(players.get(2).getId(), players.get(3).getId(), players.get(0).getId(), players.get(1).getId());
        assertThat(review.preview().lines()).extracting(line -> line.amount().intValueExact())
                .containsExactly(125000, 125000, 75000, 75000);
        assertThat(vouchers.register(id).entries()).isEmpty();

        var command = new Confirmation(draft, review.version(), UUID.randomUUID(), false);
        var entries = submit("/issue", command, VoucherService.Register.class).entries();
        assertThat(entries).hasSize(4);
        assertThat(submit("/issue", command, VoucherService.Register.class).entries()).isEqualTo(entries);
        assertThat(entries).extracting(e -> e.document().instructions()).containsExactlyElementsOf(review.instructions());
        var original = entries.get(0);
        var code = original.document().code();
        var png = download("/" + code + "/png");
        assertThat(png).startsWith((byte) 137, (byte) 80).isEqualTo(download("/" + code + "/png"));
        var change = new Change(Action.VOID, original.revision(), null, "Исправление для одного игрока");
        submit("/" + code + "/history", change, VoucherService.Register.class);
        mvc.perform(get(url + "/" + code + "/png").with(user(owner))).andExpect(status().isNotFound());
        String path = "/" + code + "/replacement";
        var next = submit(path + "/preview", draft, VoucherService.Review.class);
        var replace = new Confirmation(draft, next.version(), UUID.randomUUID(), true);
        var active = submit(path, replace, VoucherService.Register.class).entries().stream().filter(e -> !e.revoked()).toList();
        assertThat(active).hasSize(4).containsAll(entries.subList(1, 4));
        assertThat(active).filteredOn(e -> code.equals(e.document().replaces())).hasSize(1);
        assertArchive(active);
        assertThat(log.list(id)).isEmpty();
    }

    private void assertArchive(List<Entry> active) throws Exception {
        var files = new HashSet<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(download("/zip")))) {
            for (var item = zip.getNextEntry(); item != null; item = zip.getNextEntry()) {
                assertThat(files.add(item.getName())).isTrue();
                assertThat(zip.readAllBytes()).isEqualTo(download("/" + item.getName().replace(".png", "/png")));
            }
        }
        assertThat(files).containsExactlyInAnyOrderElementsOf(active.stream().map(e -> e.document().code() + ".png").toList());
    }

    @Test
    void kingRefusesEqualScoresThenIssuesTwoPersonalAwardsWithOneReminderDate() throws Exception {
        var sample = prepare("KING");
        mvc.perform(get(url).with(user(owner))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AMBIGUOUS"));
        jdbc.update("""
                UPDATE king_of_court_player_stats_db SET total_points=23 WHERE player_id=? AND
                tournament_king_id IN (SELECT id FROM tournament_king_of_court_db WHERE tournament_id=?)
                """, sample.players().get(2).getId(), id);
        entities.clear();
        var local = ZoneId.of("America/Argentina/Buenos_Aires");
        var expires = LocalDate.now(local).plusMonths(3);
        var draft = new Draft(new Prize(Kind.VOUCHER, Basis.PERSON, BigDecimal.valueOf(100000), ""),
                new Prize(Kind.VOUCHER, Basis.PERSON, BigDecimal.valueOf(50000), ""), expires, List.of("es", "ru"));
        var review = submit("/preview", draft, VoucherService.Review.class);
        var confirmation = new Confirmation(draft, review.version(), UUID.randomUUID(), false);
        var entries = submit("/issue", confirmation, VoucherService.Register.class).entries();
        assertThat(entries).extracting(e -> e.document().line().winner().playerId())
                .containsExactly(sample.players().get(2).getId(), sample.players().get(0).getId());
        assertThat(entries).extracting(e -> e.document().line().amount().intValueExact()).containsExactly(100000, 50000);
        var due = expires.minusMonths(1).atStartOfDay(local).toOffsetDateTime();
        var first = entries.get(0);
        var reminder = new VoucherLog.Due(id, first.document().code());
        assertThat(log.due(due.minusSeconds(1))).doesNotContain(reminder);
        assertThat(log.due(due)).contains(reminder);
        submit("/" + reminder.code() + "/history", new Change(Action.USED, first.revision(), review.preview().issued(),
                "Подтверждение партнёра"), VoucherService.Register.class);
        assertThat(log.due(due)).doesNotContain(reminder);
        assertThat(log.list(id)).isEmpty();
    }
}
