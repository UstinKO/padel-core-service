package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import org.junit.jupiter.api.Test;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.MessageSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.MediaType;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"spring.mail.username=test@example.test", "spring.mail.password=test",
        "spring.security.oauth2.client.registration.google.client-id=test", "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test", "app.scheduling.enabled=false", "telegram.enabled=false",
        "telegram.players.enabled=false", "telegram.players.automatic-enabled=false", "app.analytics.meta.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class ConductHistoryActionHelpTest {
    @Autowired MockMvc mvc;
    @Autowired ConductHistoryHelpFixtures fixtures;
    @Autowired TournamentConductHistory history;
    @Autowired RoundRobinHelpFixtures roundRobin;
    @Autowired KingOfCourtService kings;
    @Autowired MessageSource messages;

    @ParameterizedTest
    @ValueSource(strings = {"ru", "es", "en"})
    void reviewWarningsAndEmptyHistoryHaveLocalizedIndependentHelp(String lang) throws Exception {
        var account = fixtures.account(OwnerRole.SUPER_ADMIN, "Qa-only");
        var ready = page(account, account.ready(), account.ready().checkpoint(), lang);
        assertThat(ready).contains("data-help-topic=\"history-checkpoint\"", "data-help-topic=\"history-restore\"",
                "data-help-topic=\"history-later\"", "name=\"expectedVersion\"");
        assertThat(page(account, account.ready(), account.ready().baseline(), lang))
                .contains("data-help-topic=\"history-active-roster\"", "data-help-topic=\"history-restore\"");
        assertThat(page(account, account.blocked(), account.blocked().checkpoint(), lang))
                .contains("data-help-topic=\"history-roster\"").doesNotContain("data-help-topic=\"history-restore\"");
        assertThat(page(account, account.cancelled(), account.cancelled().checkpoint(), lang))
                .contains("data-help-topic=\"history-cancelled\"").doesNotContain("data-help-topic=\"history-restore\"");
        var empty = mvc.perform(get(path(account.empty())).param("lang", lang).with(user(account.owner())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(empty).contains("data-help-topic=\"history-open\"")
                .doesNotContain("data-help-topic=\"history-version\"", "data-help-topic=\"history-restore\"");
        var stale = mvc.perform(get(path(account.ready().id())).param("lang", lang)
                        .flashAttr("conductError", "conduct.history.stale").with(user(account.owner())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(stale).contains("data-help-topic=\"history-stale\"");
    }

    @ParameterizedTest
    @EnumSource(value = OwnerRole.class, names = {"SUPER_ADMIN", "ADMIN", "ORGANIZER", "CLUB_ADMIN"})
    void onlyExistingTournamentAccessCanReachHistory(OwnerRole role) throws Exception {
        var account = fixtures.account(role, "Qa-only");
        page(account, account.ready(), account.ready().checkpoint(), "ru");
        var foreign = fixtures.account(OwnerRole.CLUB_ADMIN, "Qa-only");
        if (role == OwnerRole.CLUB_ADMIN || role == OwnerRole.ORGANIZER) {
            var result = mvc.perform(get(path(foreign.ready().id())).with(user(account.owner())))
                    .andReturn().getResponse();
            assertThat(result.getStatus()).isIn(302, 403);
            if (result.getStatus() == 302) {
                assertThat(result.getRedirectedUrl()).isEqualTo("/error/403");
            }
            var write = mvc.perform(post(path(foreign.ready().id()) + "/" + foreign.ready().checkpoint() + "/restore")
                            .param("expectedVersion", Long.toString(foreign.ready().latest()))
                            .with(csrf()).with(user(account.owner())))
                    .andReturn().getResponse();
            assertThat(write.getStatus()).isIn(302, 403);
            if (write.getStatus() == 302) {
                assertThat(write.getRedirectedUrl()).isEqualTo("/error/403");
            }
            assertThat(history.revision(foreign.ready().id())).isEqualTo(foreign.ready().latest());
        } else {
            page(account, foreign.ready(), foreign.ready().checkpoint(), "ru");
        }
    }

    @Test
    void finishedEditorKeepsWireVersionAndRejectsAnUnauthorizedWrite() throws Exception {
        var owner = roundRobin.owner(OwnerRole.CLUB_ADMIN, "Qa-only");
        var foreign = roundRobin.owner(OwnerRole.CLUB_ADMIN, "Qa-only");
        var event = roundRobin.event(owner);
        roundRobin.initialize(event, RoundRobinScoringMode.POINTS);
        roundRobin.scoreAll(event, RoundRobinScoringMode.POINTS);
        roundRobin.finish(event);

        String editor = "/admin/tournaments/" + event.getId() + "/finished-results";
        String data = editor + "/data";
        long version = history.revision(event.getId());
        mvc.perform(get(editor).with(user(owner))).andExpect(status().isOk());
        mvc.perform(get(data).with(user(owner)).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version))
                .andExpect(jsonPath("$.format").value("ROUND_ROBIN"))
                .andExpect(jsonPath("$.teams").isNotEmpty())
                .andExpect(jsonPath("$.matches[0].firstScore").value(20));
        mvc.perform(get(data).with(user(foreign)).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());

        String stale = """
                {"expectedVersion":%d,"confirmed":true,"matches":[]}
                """.formatted(version - 1);
        mvc.perform(post(data).with(user(owner)).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(stale))
                .andExpect(status().isForbidden());
        mvc.perform(post(data).param("lang", "en").with(user(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(stale))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(messages.getMessage("conduct.history.stale", null, Locale.ENGLISH)));
        assertThat(history.revision(event.getId())).isEqualTo(version);
    }

    @Test
    void additionalPointsKeepVersionAndReplayHeadersAtTheNewBoundary() throws Exception {
        var account = fixtures.account(OwnerRole.CLUB_ADMIN, "Qa-only");
        var event = account.ready();
        var king = kings.getCurrentState(event.king());
        var playerId = king.getCourts().get(0).getTeams().get(0).getPlayers().get(0).getId();
        String path = "/admin/tournaments/" + event.id() + "/additional-points";
        var key = UUID.randomUUID().toString();
        mvc.perform(get(path).with(user(account.owner())).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conductVersion").value(event.latest()))
                .andExpect(jsonPath("$.players").isNotEmpty());

        var command = post(path).with(user(account.owner())).with(csrf()).accept(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .param("expectedConductVersion", Long.toString(event.latest()))
                .param("playerId", playerId.toString())
                .param("roundNumber", "0")
                .param("delta", "2");
        var saved = mvc.perform(command).andExpect(status().isNoContent())
                .andExpect(header().exists("X-Conduct-Version")).andReturn().getResponse();
        long latest = Long.parseLong(saved.getHeader("X-Conduct-Version"));
        assertThat(latest).isGreaterThan(event.latest());

        mvc.perform(command).andExpect(status().isConflict())
                .andExpect(header().string("X-Conduct-Replayed", "true"));
        mvc.perform(get(path).with(user(account.owner())).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conductVersion").value(latest))
                .andExpect(jsonPath("$.entries.length()").value(1L))
                .andExpect(jsonPath("$.entries[0].delta").value(2));
    }

    private String page(ConductHistoryHelpFixtures.Account account, ConductHistoryHelpFixtures.Event event,
                        long version, String lang) throws Exception {
        var html = mvc.perform(get(path(event.id())).param("version", Long.toString(version)).param("lang", lang)
                        .with(user(account.owner()))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var buttons = Pattern.compile("<button\\b[^>]*data-action-help\\b[^>]*>").matcher(html)
                .results().map(match -> match.group()).toList();
        assertThat(buttons).isNotEmpty().allSatisfy(button -> assertThat(button)
                .contains("type=\"button\"", "data-help-title=\"")
                .doesNotContain("??", "data-help-title=\"\"", "data-help-text=\"\""));
        for (var tag : new String[]{"summary", "a", "button", "label"}) {
            assertThat(Pattern.compile("<" + tag + "\\b[^>]*>(?:(?!</" + tag + ">).)*<button[^>]*data-action-help", Pattern.DOTALL)
                    .matcher(html).find()).as("Подсказка вне %s", tag).isFalse();
        }
        return html;
    }

    private String path(long event) {
        return "/admin/tournaments/" + event + "/conduct-history";
    }
}
