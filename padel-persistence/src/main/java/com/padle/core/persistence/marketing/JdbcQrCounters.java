package com.padle.core.persistence.marketing;

import com.padle.core.application.marketing.QrCounters;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcQrCounters implements QrCounters {
    private final JdbcTemplate jdbc;

    public void increment(LocalDate date, String source, String destination) {
        try {
            jdbc.update("""
                    INSERT INTO marketing_qr_daily_db (fecha, origen, destino, aperturas)
                    VALUES (?, ?, ?, 1)
                    ON CONFLICT (fecha, origen, destino)
                    DO UPDATE SET aperturas = marketing_qr_daily_db.aperturas + 1
                    """, Date.valueOf(date), source, destination);
        } catch (DataAccessException failure) {
            throw new QrCounters.WriteFailure(failure);
        }
    }

    public List<Day> findDays(LocalDate from, LocalDate to, String source) {
        return jdbc.query("""
                SELECT fecha,
                       SUM(CASE WHEN destino = 'site' THEN aperturas ELSE 0 END) AS site,
                       SUM(CASE WHEN destino = 'telegram' THEN aperturas ELSE 0 END) AS telegram
                FROM marketing_qr_daily_db
                WHERE origen = ? AND fecha BETWEEN ? AND ?
                GROUP BY fecha ORDER BY fecha
                """, (rs, row) -> new Day(rs.getDate("fecha").toLocalDate(),
                        rs.getLong("site"), rs.getLong("telegram")),
                source, Date.valueOf(from), Date.valueOf(to));
    }
}
