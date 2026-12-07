package com.padle.core.persistence.testtournament;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.UUID;

final class TestRegistrationWrites {
    private TestRegistrationWrites() {}

    static int nextRegistrationPosition(Connection conn, Long tournamentId) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement(
                "SELECT COALESCE(MAX(position), 0) + 1 FROM tournament_registrations_db WHERE tournament_id = ?")) {
            statement.setLong(1, tournamentId);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        }
    }

    /**
     * На ID регистрации ссылаются оплаты, атрибуция и история отмен. Поля новой заявки
     * заменяются, а старый идентификатор пары и её одноразовые ссылки не переносятся.
     */
    static void saveRegistration(Connection conn, Long tournamentId, Long playerId, Long partnerId,
                                 Long mainPlayerId, UUID bookingId, LocalDateTime bookedAt, Integer position,
                                 String status, Integer waitlistPosition) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement("""
                WITH saved AS (
                INSERT INTO tournament_registrations_db AS previous
                    (tournament_id, player_id, registration_date, queued_at, status, position, waitlist_position,
                     is_active, is_double_registration, main_player_id, partner_id, pair_booking_id, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, true, ?, ?, ?, ?, NOW())
                ON CONFLICT (tournament_id, player_id) DO UPDATE SET
                    registration_date = EXCLUDED.registration_date, queued_at = EXCLUDED.queued_at,
                    status = EXCLUDED.status, position = EXCLUDED.position, waitlist_position = EXCLUDED.waitlist_position,
                    is_active = true, updated_at = NOW(),
                    is_double_registration = EXCLUDED.is_double_registration, main_player_id = EXCLUDED.main_player_id,
                    partner_id = EXCLUDED.partner_id, pair_booking_id = EXCLUDED.pair_booking_id,
                    partner_first_name = NULL, partner_last_name = NULL, partner_phone = NULL,
                    partner_email = NULL, partner_telegram = NULL, pair_booked_by = NULL,
                    pair_terms_version = NULL, pair_terms_accepted_at = NULL, pair_terms_accepted_by = NULL,
                    pair_terms_price_per_player = NULL, pair_terms_currency = NULL, pair_terms_free_until = NULL,
                    pair_terms_late_fraction = NULL, partner_registration_token = NULL, partner_token_expiry = NULL,
                    waitlist_confirmation_token = NULL, invitation_expires_at = NULL, invitation_attempts = 0,
                    notified_about_vacancy = false, partner_action_token = NULL, pair_proposer_reg_id = NULL,
                    share_contacts = false, solo_reminder_sent = false, final_reminder_sent = false,
                    attended = false, participation_confirmed = false, late_arrival = false, replacement_search = false
                WHERE NOT previous.is_active
                RETURNING id
                ), expired_requests AS (
                    UPDATE participation_requests_db SET superseded_at = NOW()
                    WHERE registration_id IN (SELECT id FROM saved) AND superseded_at IS NULL
                )
                SELECT id FROM saved
                """)) {
            statement.setLong(1, tournamentId);
            statement.setLong(2, playerId);
            statement.setObject(3, bookedAt);
            statement.setObject(4, bookingId == null ? null : bookedAt);
            statement.setString(5, status);
            statement.setObject(6, position);
            statement.setObject(7, waitlistPosition);
            statement.setBoolean(8, bookingId != null);
            statement.setObject(9, mainPlayerId);
            statement.setObject(10, partnerId);
            statement.setObject(11, bookingId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new AlreadyRegistered();
                }
            }
        }
    }

    static final class AlreadyRegistered extends RuntimeException {}
}
