package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.TelegramPipelineControl;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import jakarta.servlet.ServletException;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "pipeline.shared-secret=fixture-pipeline")
@AutoConfigureMockMvc
class TelegramPipelineControlIntegrationTest {
    private static final String STATUS = "/api/internal/telegram-pipeline/status";
    private static final String ADMIN = "/admin/telegram-pipeline";
    private static final String HEADER = "X-Internal-Secret";

    @Autowired TelegramPipelineControl control;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired MockMvc mvc;

    record State(boolean paused, String updatedBy, LocalDateTime updatedAt) {}

    private State state() {
        return jdbc.sql("SELECT paused, updated_by, updated_at FROM telegram_pipeline_state_db WHERE id = 1")
                .query(State.class).single();
    }

    @Test
    @Transactional
    void onlySuperAdminTogglesAndRelayReadsWithoutChangingAudit() throws Exception {
        var before = state();
        var organizer = Owner.builder().id(10L).email("organizer@example.test").role(OwnerRole.ORGANIZER).build();
        var admin = Owner.builder().id(11L).email("admin@example.test").role(OwnerRole.SUPER_ADMIN).build();
        mvc.perform(get(ADMIN).with(user(organizer))).andExpect(redirectedUrl("/admin"));
        mvc.perform(post(ADMIN + "/toggle").with(user(organizer)).with(csrf())).andExpect(redirectedUrl("/admin"));
        mvc.perform(post(ADMIN + "/toggle").with(user(admin))).andExpect(redirectedUrl("/error/403"));
        mvc.perform(get(STATUS)).andExpect(status().isForbidden());
        mvc.perform(get(STATUS).header(HEADER, "invalid")).andExpect(status().isForbidden());
        mvc.perform(get(STATUS).header(HEADER, "fixture-pipeline"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paused").value(before.paused()));
        assertThat(state()).isEqualTo(before);

        mvc.perform(post(ADMIN + "/toggle").with(user(admin)).with(csrf())).andExpect(redirectedUrl(ADMIN));
        var changed = state();
        assertThat(changed.paused()).isEqualTo(!before.paused());
        assertThat(changed.updatedBy()).isEqualTo(admin.getEmail());
        assertThat(changed.updatedAt()).isNotEqualTo(before.updatedAt());
        mvc.perform(get(STATUS).header(HEADER, "fixture-pipeline"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paused").value(changed.paused()));
        assertThat(state()).isEqualTo(changed);
    }

    @Test
    void rollbackRestoresFlagAndAudit() {
        var before = state();
        transactions.executeWithoutResult(tx -> {
            assertThat(control.togglePaused("rollback@example.test")).isEqualTo(!before.paused());
            tx.setRollbackOnly();
        });
        assertThat(state()).isEqualTo(before);
    }

    @Test
    @Transactional
    void missingStateFailsReadAndWrite() {
        jdbc.sql("DELETE FROM telegram_pipeline_state_db WHERE id = 1").update();
        assertThatThrownBy(() -> mvc.perform(get(STATUS).header(HEADER, "fixture-pipeline")))
                .isInstanceOf(ServletException.class).hasRootCauseInstanceOf(EmptyResultDataAccessException.class);
        assertThatThrownBy(() -> control.togglePaused("admin@example.test"))
                .isInstanceOf(EmptyResultDataAccessException.class);
    }

    @Test
    void concurrentTogglesBothTakeEffect() throws Exception {
        var before = state();
        var start = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(toggleAfter(start, "first@example.test"));
            var second = workers.submit(toggleAfter(start, "second@example.test"));
            boolean firstResult = first.get(15, TimeUnit.SECONDS);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(!firstResult);
            var after = state();
            assertThat(after.paused()).isEqualTo(before.paused());
            assertThat(after.updatedBy()).isEqualTo(firstResult == after.paused()
                    ? "first@example.test" : "second@example.test");
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
            jdbc.sql("""
                    UPDATE telegram_pipeline_state_db SET paused = :paused, updated_by = :actor, updated_at = :time
                    WHERE id = 1
                    """).param("paused", before.paused()).param("actor", before.updatedBy())
                    .param("time", before.updatedAt()).update();
        }
    }

    private Callable<Boolean> toggleAfter(CyclicBarrier start, String actor) {
        return () -> {
            start.await(10, TimeUnit.SECONDS);
            return control.togglePaused(actor);
        };
    }
}
