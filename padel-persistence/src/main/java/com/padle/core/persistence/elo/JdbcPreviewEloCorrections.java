package com.padle.core.persistence.elo;

import com.padle.core.application.elo.PreviewEloCorrections;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.stream.Collectors;

@Repository
@Profile("preview")
@RequiredArgsConstructor
public class JdbcPreviewEloCorrections implements PreviewEloCorrections {
    private final JdbcClient jdbc;

    @Override
    public void initialize() {
        jdbc.sql("""
                CREATE TABLE IF NOT EXISTS ui_preview.elo_score_corrections (
                    match_key text PRIMARY KEY,
                    left_score integer NOT NULL CHECK (left_score >= 0),
                    right_score integer NOT NULL CHECK (right_score >= 0),
                    reason text NOT NULL,
                    updated_at timestamptz NOT NULL DEFAULT now()
                )
                """).update();
    }

    @Override
    public Map<String, Score> scores() {
        return jdbc.sql("SELECT match_key,left_score,right_score FROM ui_preview.elo_score_corrections")
                .query((row, index) -> Map.entry(row.getString(1), new Score(row.getInt(2), row.getInt(3))))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Override
    public void save(String matchKey, int left, int right, String reason) {
        jdbc.sql("""
                INSERT INTO ui_preview.elo_score_corrections(match_key,left_score,right_score,reason)
                VALUES (:key,:left,:right,:reason)
                ON CONFLICT (match_key) DO UPDATE
                  SET left_score=excluded.left_score,right_score=excluded.right_score,
                      reason=excluded.reason,updated_at=now()
                """).param("key", matchKey).param("left", left).param("right", right)
                .param("reason", reason).update();
    }
}
