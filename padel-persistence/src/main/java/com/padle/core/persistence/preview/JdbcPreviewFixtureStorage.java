package com.padle.core.persistence.preview;

import com.padle.core.application.preview.PreviewFixtureStorage;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
@Profile("preview")
@RequiredArgsConstructor
public class JdbcPreviewFixtureStorage implements PreviewFixtureStorage {
    private final JdbcClient jdbc;

    @Override
    public long createPreviewOwner(String passwordHash) {
        return jdbc.sql("""
                INSERT INTO owners_db(email,password,first_name,last_name,role,is_active)
                VALUES ('preview-admin@example.test',:password,'Preview','Admin','SUPER_ADMIN',true) RETURNING id
                """).param("password", passwordHash).query(Long.class).single();
    }

    @Override
    public long createPreviewClub(long ownerId) {
        return jdbc.sql("""
                INSERT INTO club_db(nombre,direccion,created_by,is_active)
                VALUES ('UI v2 Preview','Synthetic',:owner,true) RETURNING id
                """).param("owner", ownerId).query(Long.class).single();
    }

    @Override
    public long createPilotClub(String name) {
        return jdbc.sql("INSERT INTO club_db(nombre,direccion,is_active) VALUES (:name,'Synthetic',true) RETURNING id")
                .param("name", name).query(Long.class).single();
    }

    @Override
    public long createPilotManager(String email, long clubId, String passwordHash) {
        return jdbc.sql("""
                INSERT INTO owners_db(email,password,first_name,last_name,role,club_id,is_active)
                VALUES (:email,:password,'Pilot','Manager','CLUB_ADMIN',:club,true) RETURNING id
                """).param("email", email).param("password", passwordHash).param("club", clubId)
                .query(Long.class).single();
    }

    @Override
    public long createPlayer(Player player) {
        return jdbc.sql("""
                INSERT INTO player_padel_db(nombre,apellido,email,password_hash,email_confirmado,activo,
                    nivel_jugador,preferred_locale,oauth2_user,telefono)
                VALUES (:firstName,:lastName,:email,:password,true,true,'C9','es',false,:phone) RETURNING id
                """).param("firstName", player.firstName()).param("lastName", player.lastName())
                .param("email", player.email()).param("password", player.passwordHash()).param("phone", player.phone())
                .query(Long.class).single();
    }

    @Override
    public long createPreviewEvent(long clubId, long ownerId, String name, TournamentType type, Modalidad mode) {
        return jdbc.sql("""
                INSERT INTO tournaments_db(club_id,nombre,fecha_inicio,hora_inicio,genero_formato,categoria_nivel,
                    tipo,modalidad,cupo_max,precio,estado,contacto_organizador,is_active,created_by)
                VALUES (:club,:name,current_date+7,'12:00','MIXTO','C9',:type,:mode,1,0,
                    'REGISTRO_ABIERTO','+5491123456789',true,:owner) RETURNING id
                """).param("club", clubId).param("owner", ownerId).param("name", name)
                .param("type", type.name()).param("mode", mode.name()).query(Long.class).single();
    }

    @Override
    public long createPilotEvent(long clubId, long ownerId, String name, int capacity) {
        return jdbc.sql("""
                INSERT INTO tournaments_db(club_id,nombre,fecha_inicio,hora_inicio,genero_formato,categoria_nivel,
                    tipo,modalidad,cupo_max,precio,estado,contacto_organizador,is_active,created_by,owner_id)
                VALUES (:club,:name,current_date+7,'12:00','MIXTO','C9','AMERICANO_TEAMS','DOBLES',:capacity,0,
                    'REGISTRO_ABIERTO','+5491123456789',true,:owner,:owner) RETURNING id
                """).param("club", clubId).param("name", name).param("capacity", capacity)
                .param("owner", ownerId).query(Long.class).single();
    }

    @Override
    public long createRegistration(long eventId, long playerId, RegistrationStatus status, boolean paired) {
        boolean waiting = status == RegistrationStatus.WAITLIST;
        return jdbc.sql("""
                INSERT INTO tournament_registrations_db(tournament_id,player_id,main_player_id,status,
                    is_active,is_double_registration,position,waitlist_position,registration_date)
                VALUES (:event,:player,:player,:status,true,:paired,:position,:waiting,localtimestamp) RETURNING id
                """).param("event", eventId).param("player", playerId).param("status", status.name())
                .param("paired", paired).param("position", waiting ? null : 1)
                .param("waiting", waiting ? 1 : null).query(Long.class).single();
    }

    @Override
    public void linkPair(long firstRegistrationId, long secondRegistrationId, long firstPlayerId, long secondPlayerId) {
        jdbc.sql("""
                UPDATE tournament_registrations_db SET main_player_id=:first, pair_booking_id=:booking,
                    partner_id=CASE WHEN player_id=:first THEN :second ELSE :first END WHERE id IN (:one,:two)
                """).param("first", firstPlayerId).param("second", secondPlayerId).param("booking", UUID.randomUUID())
                .param("one", firstRegistrationId).param("two", secondRegistrationId).update();
    }

    @Override
    public void deleteEventPaymentAndMarketingData(long eventId) {
        jdbc.sql("DELETE FROM marketing_events_db WHERE tournament_id=:id").param("id", eventId).update();
        jdbc.sql("""
                DELETE FROM marketing_payment_progress_db WHERE payment_id IN (SELECT p.id FROM payments_db p
                    JOIN tournament_registrations_db r ON r.id=p.registration_id WHERE r.tournament_id=:id)
                """).param("id", eventId).update();
        List.of("marketing_events_db", "marketing_paid_slots_db", "marketing_registrations_db", "payments_db")
                .forEach(table -> jdbc.sql("""
                        DELETE FROM %s WHERE registration_id IN
                            (SELECT id FROM tournament_registrations_db WHERE tournament_id=:id)
                        """.formatted(table)).param("id", eventId).update());
    }
}
