package com.padle.core.persistence.publication;

import com.padle.core.application.publication.TournamentSocialPackages;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcTournamentSocialPackages implements TournamentSocialPackages {

    private static final String METADATA = "version, saved_at, saved_by, format, "
            + "finalist_card IS NOT NULL AS has_finalist, bracket_card IS NOT NULL AS has_bracket";

    private final JdbcClient jdbc;

    @Override
    public Optional<Metadata> findMetadata(long tournamentId) {
        return jdbc.sql("SELECT " + METADATA + " FROM tournament_social_packages WHERE tournament_id = :id")
                .param("id", tournamentId).query(JdbcTournamentSocialPackages::metadata).optional();
    }

    @Override
    public Optional<Metadata> save(long tournamentId, long expectedVersion, String author, Content content) {
        String statement = expectedVersion == 0 ? """
                INSERT INTO tournament_social_packages
                    (tournament_id, version, saved_at, saved_by, format, instagram, telegram, primary_card, finalist_card, bracket_card)
                VALUES (:id, :version + 1, CURRENT_TIMESTAMP, :author, :format, :instagram, :telegram, :primary, :finalist, :bracket)
                ON CONFLICT (tournament_id) DO NOTHING
                """ : """
                UPDATE tournament_social_packages
                SET version = version + 1, saved_at = CURRENT_TIMESTAMP, saved_by = :author,
                    format = :format, instagram = :instagram, telegram = :telegram,
                    primary_card = :primary, finalist_card = :finalist, bracket_card = :bracket
                WHERE tournament_id = :id AND version = :version
                """;
        return jdbc.sql(statement + " RETURNING " + METADATA)
                .param("id", tournamentId).param("version", expectedVersion)
                .param("author", author).param("format", content.format().name())
                .param("instagram", content.instagram()).param("telegram", content.telegram())
                .param("primary", content.primary(), Types.BINARY).param("finalist", content.finalist(), Types.BINARY)
                .param("bracket", content.bracket(), Types.BINARY)
                .query(JdbcTournamentSocialPackages::metadata).optional();
    }

    private static Metadata metadata(ResultSet row, int number) throws SQLException {
        return new Metadata(row.getLong("version"), row.getObject("saved_at", OffsetDateTime.class),
                row.getString("saved_by"), Format.valueOf(row.getString("format")),
                row.getBoolean("has_finalist"), row.getBoolean("has_bracket"));
    }

    @Override
    public Optional<Card> findCard(long tournamentId, long version, Slot slot) {
        String column = switch (slot) {
            case PRIMARY -> "primary_card";
            case FINALIST -> "finalist_card";
            case BRACKET -> "bracket_card";
        };
        return jdbc.sql("""
                SELECT format, %1$s AS card FROM tournament_social_packages
                WHERE tournament_id = :id AND version = :version AND %1$s IS NOT NULL
                """.formatted(column))
                .param("id", tournamentId).param("version", version)
                .query((row, number) -> new Card(Format.valueOf(row.getString("format")), row.getBytes("card")))
                .optional();
    }

    @Override
    public Optional<Content> findContent(long tournamentId, long version) {
        return jdbc.sql("""
                SELECT format, instagram, telegram, primary_card, finalist_card, bracket_card
                FROM tournament_social_packages WHERE tournament_id = :id AND version = :version
                """)
                .param("id", tournamentId).param("version", version)
                .query((row, number) -> new Content(Format.valueOf(row.getString("format")),
                        row.getString("instagram"), row.getString("telegram"), row.getBytes("primary_card"),
                        row.getBytes("finalist_card"), row.getBytes("bracket_card"))).optional();
    }
}
