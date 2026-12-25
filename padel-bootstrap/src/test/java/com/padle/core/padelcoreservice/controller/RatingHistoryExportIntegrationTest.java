package com.padle.core.padelcoreservice.controller;

import com.padle.core.application.admin.RatingHistoryExport;
import com.padle.core.padelcoreservice.preview.PilotEloRefresh;
import com.padle.core.web.admin.RatingHistoryExportController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com", "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key", "recaptcha.secret-key=test-secret-key"
})
class RatingHistoryExportIntegrationTest {
    private static final String URL = "/admin/export/rating-history";
    @Autowired MockMvc mockMvc;
    @MockitoBean PilotEloRefresh refresh;

    @Test
    void redirectsAnonymousUser() throws Exception {
        mockMvc.perform(get(URL)).andExpect(redirectedUrl("/login"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ORGANIZER", "CLUB_ADMIN", "ADMIN", "PLAYER"})
    void deniesEveryOtherRole(String role) throws Exception {
        mockMvc.perform(get(URL).with(user("other@example.test").roles(role)))
                .andExpect(redirectedUrl("/error/403"))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION));
    }

    @Test
    void allowsSuperAdminAndDisablesCaching() throws Exception {
        byte[] archive = {1, 2, 3};
        when(refresh.exportHistoricalInputs()).thenReturn(archive);
        mockMvc.perform(get(URL).with(user("admin@example.test").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(content().bytes(archive))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"1padel-rating-history.zip\""));
    }

    @Test
    void returnsNoPartialArchiveWhenRefreshIsUnavailable() throws Exception {
        var response = new RatingHistoryExportController(Optional.empty()).download();
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).isNull();
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    }
    @Test
    void historicalImportRequiresSuperAdminAndCsrf() throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "event.json", "application/json", "{}".getBytes());
        var upload = "/admin/import/rating-history";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(upload).file(file)
                .with(user("other@example.test").roles("ADMIN"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(redirectedUrl("/error/403"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(upload).file(file)
                .with(user("admin@example.test").roles("SUPER_ADMIN")))
                .andExpect(redirectedUrl("/error/403"));
        org.mockito.Mockito.when(refresh.importHistoricalEvent(org.mockito.ArgumentMatchers.any(byte[].class),
                org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.eq("admin@example.test")))
                .thenReturn(new RatingHistoryExport.ImportResult(false, 80, null, null));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(upload).file(file)
                .with(user("admin@example.test").roles("SUPER_ADMIN"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matches").value(80));
    }
    @Autowired com.padle.core.application.elo.EloMatchHistory history;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void storesImportedEventInDatabase() {
        history.lockImports();
        history.saveImportedEvent("test-import", "{\"event\":1}", "test-admin");
        assertThat(history.importedEvents()).contains("{\"event\":1}");
    }
}
