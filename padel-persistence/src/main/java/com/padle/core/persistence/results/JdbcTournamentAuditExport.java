package com.padle.core.persistence.results;

import com.padle.core.application.results.TournamentAuditExport;
import io.micrometer.core.annotation.Timed;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Repository
public class JdbcTournamentAuditExport implements TournamentAuditExport {

    private final JdbcTemplate jdbcTemplate;
    private final String exportQuery;

    public JdbcTournamentAuditExport(JdbcTemplate jdbcTemplate) throws IOException {
        this.jdbcTemplate = jdbcTemplate;
        this.exportQuery = new ClassPathResource("sql/tournament-audit-export.sql")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @Override
    @Timed("admin.tournaments.audit.export.time")
    @Transactional(readOnly = true, timeout = 30)
    public String exportJson() {
        return jdbcTemplate.queryForObject(exportQuery, String.class);
    }
}
