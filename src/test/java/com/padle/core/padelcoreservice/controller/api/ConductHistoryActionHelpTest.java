package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
