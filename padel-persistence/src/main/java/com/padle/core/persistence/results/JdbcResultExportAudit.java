package com.padle.core.persistence.results;

import com.padle.core.application.results.ResultExportAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcResultExportAudit implements ResultExportAudit {

    private final JdbcClient jdbc;

    @Override
    @Transactional
    public void record(Entry entry) {
        jdbc.sql("""
                INSERT INTO tournament_result_exports
                    (actor, tournament_id, file_format, contacts, participant_count, match_count)
                VALUES (:actor, :tournamentId, :format, :contacts, :participantCount, :matchCount)
                """)
                .param("actor", entry.actor())
                .param("tournamentId", entry.tournamentId())
                .param("format", entry.format().name())
                .param("contacts", entry.contacts())
                .param("participantCount", entry.participantCount())
                .param("matchCount", entry.matchCount())
                .update();
    }
}
