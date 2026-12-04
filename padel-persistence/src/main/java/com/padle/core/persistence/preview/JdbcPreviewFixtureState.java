package com.padle.core.persistence.preview;

import com.padle.core.application.preview.PreviewFixtureState;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
@Profile("preview")
@RequiredArgsConstructor
public class JdbcPreviewFixtureState implements PreviewFixtureState {
    private final JdbcClient jdbc;

    @Override
    public Optional<String> read(UUID instanceId) {
        return jdbc.sql("SELECT state::text FROM ui_preview.control WHERE instance_id=:id AND state IS NOT NULL")
                .param("id", instanceId).query(String.class).optional();
    }

    @Override
    public Optional<String> readPlayoff(UUID instanceId) {
        return jdbc.sql("SELECT (state->'playoffPilot')::text FROM ui_preview.control WHERE instance_id=:id")
                .param("id", instanceId).query(String.class).optional();
    }

    @Override
    public String lock(UUID instanceId) {
        if (!"padel_ui_v2_preview".equals(jdbc.sql("SELECT current_database()").query(String.class).single())) {
            throw new IllegalStateException("Неверная база preview");
        }
        return jdbc.sql("""
                SELECT COALESCE(state::text,'') FROM ui_preview.control WHERE instance_id=:id FOR UPDATE
                """).param("id", instanceId).query(String.class).optional()
                .orElseThrow(() -> new IllegalStateException("Маркер preview отсутствует или не совпадает"));
    }

    @Override
    public void lockPlayoff(UUID instanceId) {
        jdbc.sql("SELECT instance_id FROM ui_preview.control WHERE instance_id=:id FOR UPDATE")
                .param("id", instanceId).query(UUID.class).optional()
                .orElseThrow(() -> new IllegalStateException("Маркер preview не совпадает"));
    }

    @Override
    public void save(UUID instanceId, String json) {
        jdbc.sql("""
                UPDATE ui_preview.control
                SET state=COALESCE(state,'{}'::jsonb) || CAST(:state AS jsonb) WHERE instance_id=:id
                """).param("state", json).param("id", instanceId).update();
    }

    @Override
    public void savePlayoff(UUID instanceId, String json) {
        jdbc.sql("""
                UPDATE ui_preview.control
                SET state=jsonb_set(state,'{playoffPilot}',CAST(:state AS jsonb)) WHERE instance_id=:id
                """).param("state", json).param("id", instanceId).update();
    }
}
