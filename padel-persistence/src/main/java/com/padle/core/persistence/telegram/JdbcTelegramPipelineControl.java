package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.TelegramPipelineControl;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcTelegramPipelineControl implements TelegramPipelineControl {

    private final JdbcClient jdbc;

    @Override
    @Transactional(readOnly = true)
    public boolean isPaused() {
        return jdbc.sql("SELECT paused FROM telegram_pipeline_state_db WHERE id = 1")
                .query(Boolean.class).single();
    }

    @Override
    @Transactional
    public boolean togglePaused(String updatedBy) {
        return jdbc.sql("""
                UPDATE telegram_pipeline_state_db
                SET paused = NOT paused, updated_by = :actor, updated_at = :updatedAt
                WHERE id = 1
                RETURNING paused
                """)
                .param("actor", updatedBy)
                .param("updatedAt", LocalDateTime.now())
                .query(Boolean.class).single();
    }
}
