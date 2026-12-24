package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.metrics.EmailMetricsService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.email.daily-limit=1",
        "app.scheduling.enabled=false",
        "telegram.enabled=false",
        "recaptcha.enabled=false",
        "app.auth.google-enabled=false"
})
@AutoConfigureMockMvc
class AdminEmailMetricsIntegrationTest {
    private static final String STATISTICS = "/api/admin/email-stats";
    private static final String DAILY_COUNT = "/api/admin/email-daily-count";

    @Autowired MockMvc mvc;
    @Autowired MeterRegistry meters;
    @Autowired EmailMetricsService emailMetrics;

    @Test
    void requiresAnAuthorizedAdministratorOnBothRoutes() throws Exception {
        for (String path : List.of(STATISTICS, DAILY_COUNT)) {
            mvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(user("club").roles("CLUB_ADMIN")).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void preservesBothPayloadsAndTheirInstrumentation() throws Exception {
        emailMetrics.recordEmailAttempt("fixture");
        emailMetrics.recordEmailAttempt("fixture");
        double requests = count("admin.email.stats.access");
        double responses = count("admin.email.stats.access.by.result", "result", "ResponseEntity");

        mvc.perform(get(STATISTICS).with(user("organizer").roles("ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"dailyCount":2,"dailyLimit":1,"remainingQuota":0,"usagePercentage":200.0}
                        """, JsonCompareMode.STRICT));
        mvc.perform(get(DAILY_COUNT).with(user("admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"dailyCount":2,"dailyLimit":1,"remainingQuota":-1,"usagePercentage":200.0}
                        """, JsonCompareMode.STRICT));

        assertThat(count("admin.email.stats.access")).isEqualTo(requests + 1);
        assertThat(count("admin.email.stats.access.by.result", "result", "ResponseEntity")).isEqualTo(responses + 1);
        assertThat(meters.get("admin.email.stats.time").timer().count()).isPositive();
        assertThat(meters.get("admin.email.daily.count.time").timer().count()).isPositive();
    }

    private double count(String name, String... tags) {
        var counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }
}
