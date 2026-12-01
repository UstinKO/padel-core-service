package com.padle.core.persistence.identity;

import com.padle.core.application.tournament.Nivel;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PlayerRepository extends JpaRepository<PlayerPadel, Long> {

    @Query("SELECT p FROM PlayerPadel p WHERE p.activo = true ORDER BY p.id")
    List<PlayerPadel> findAudiencePlayers();

    @Modifying
    @Query("UPDATE PlayerPadel p SET p.nombre = :nombre, p.apellido = :apellido WHERE p.id = :id")
    int actualizarNombre(@Param("id") Long id, @Param("nombre") String nombre, @Param("apellido") String apellido);

    @Modifying
    @Query("""
            UPDATE PlayerPadel p SET p.nivelJugador = :nivel, p.fechaActualizacion = :updatedAt
            WHERE p.id = :id AND p.activo = true
            """)
    int actualizarNivelActivo(@Param("id") Long id, @Param("nivel") Nivel nivel,
                              @Param("updatedAt") LocalDateTime updatedAt);

    @Query("SELECT p.nivelJugador FROM PlayerPadel p WHERE p.id = :id")
    Optional<Nivel> findNivelById(@Param("id") Long id);

    Optional<PlayerPadel> findByEmail(String email);

    Optional<PlayerPadel> findByTelefono(String telefono);  // Добавляем этот метод

    boolean existsByEmail(String email);

    boolean existsByTelefono(String telefono);

    @Query(value = "SELECT player_claim_phone(:phone)", nativeQuery = true)
    Optional<String> claimPhoneKey(@Param("phone") String phone);

    @Query(value = """
            SELECT p.* FROM player_padel_db p
            WHERE p.activo = true AND player_claim_phone(p.telefono) = :key
            ORDER BY p.id
            """, nativeQuery = true)
    List<PlayerPadel> findClaimPhoneMatches(@Param("key") String key);

    @Query(value = """
            SELECT p.* FROM player_padel_db p
            WHERE p.activo = true AND (
                player_claim_phone(p.telefono) = player_claim_phone(:phone)
                OR regexp_replace(p.telefono, '[^0-9]', '', 'g') = :digits)
            ORDER BY p.id
            """, nativeQuery = true)
    List<PlayerPadel> findRosterPhoneMatches(@Param("phone") String phone, @Param("digits") String digits);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PlayerPadel p WHERE p.id IN :ids ORDER BY p.id")
    List<PlayerPadel> lockPlayers(@Param("ids") List<Long> ids);

    boolean existsByIdAndEmailAndActivoTrue(Long id, String email);

    @Query(value = """
            SELECT EXISTS(SELECT 1 FROM player_padel_db p WHERE p.id=:id AND p.email=:email AND p.activo)
              AND NOT EXISTS(SELECT 1 FROM guest_profile_claims c WHERE c.guest_id=:id
                AND c.approved_at IS NOT NULL AND c.resolved_player_id<>c.guest_id)
            """, nativeQuery = true)
    boolean existsUsableIdentity(@Param("id") Long id, @Param("email") String email);

    @Query(value = """
            SELECT EXISTS(SELECT 1 FROM guest_profile_claims WHERE guest_id=:id
              AND approved_at IS NOT NULL AND resolved_player_id<>guest_id)
            """, nativeQuery = true)
    boolean existsMergedIdentity(@Param("id") Long id);

    boolean existsByEmailIgnoreCase(String email);

    Optional<PlayerPadel> findByCodigoConfirmacion(String codigoConfirmacion);

    long countByActivoTrue();

    @Query("SELECT p FROM PlayerPadel p ORDER BY p.fechaRegistro DESC LIMIT :limit")
    List<PlayerPadel> findTopByOrderByFechaRegistroDesc(@Param("limit") int limit);

    @Query("SELECT p FROM PlayerPadel p ORDER BY p.fechaRegistro DESC")
    List<PlayerPadel> findAllByOrderByFechaRegistroDesc();

    Optional<PlayerPadel> findByTelegramUsername(String telegramUsername);

    List<PlayerPadel> findAllByTelegramUsernameIgnoreCaseAndActivoTrue(String telegramUsername);

    @Query(value = """
            SELECT p.* FROM player_padel_db p WHERE p.activo = true AND (
              unaccent(lower(concat_ws(' ',p.nombre,p.apellido))) LIKE unaccent(lower('%' || :query || '%'))
              OR lower(p.email) LIKE lower('%' || :query || '%')
              OR (length(:digits) >= 4 AND regexp_replace(coalesce(p.telefono,''),'\\D','','g') LIKE '%' || :digits || '%')
              OR lower(replace(coalesce(p.telegram_username,''),'@','')) LIKE lower('%' || :telegram || '%'))
            ORDER BY p.nombre,p.apellido,p.id LIMIT 20
            """, nativeQuery = true)
    List<PlayerPadel> searchRosterCandidates(@Param("query") String query, @Param("digits") String digits,
                                           @Param("telegram") String telegram);

    boolean existsByTelegramUsernameIgnoreCase(String telegramUsername);

    // Поиск по имени/фамилии/email, телефону и Telegram username.
    // Native-запрос (не JPQL) — нужны regexp_replace/RIGHT для нормализации телефона: оба
    // значения (запрос и сохранённый телефон) сравниваются по последним 10 цифрам — тот же
    // эвристический приём, что и в PlayerDuplicatesAuditService, чтобы
    // "+54 9 11 2233-4455" и "011 2233-4455" (разная длина из-за кода страны/городского кода)
    // совпадали. :phoneDigits — уже нормализован так же (см. PlayerService.extractPhoneDigits);
    // пустая строка, если цифр меньше 4 — ветка не активируется (не "найти всех с телефоном").
    // Telegram — без учёта регистра и лидирующего '@' с обеих сторон.
    // unaccent() на имени/фамилии и на запросе с обеих сторон — «Max» находит «Máximo».
    // Email/телефон/Telegram не содержат диакритических символов — unaccent на них избыточен.
    @Query(value = "SELECT p.* FROM player_padel_db p WHERE p.activo = true AND p.id <> :excludeId " +
           "AND p.id NOT IN (" +
           "  SELECT tr.player_id FROM tournament_registrations_db tr " +
           "  WHERE tr.tournament_id = :tournamentId AND tr.is_active = true" +
           ") " +
           "AND (unaccent(LOWER(p.nombre)) LIKE unaccent(LOWER('%' || :query || '%')) " +
           "  OR unaccent(LOWER(p.apellido)) LIKE unaccent(LOWER('%' || :query || '%')) " +
           "  OR LOWER(p.email) LIKE LOWER('%' || :query || '%') " +
           "  OR (:phoneDigits <> '' AND " +
           "      RIGHT(regexp_replace(COALESCE(p.telefono, ''), '\\D', '', 'g'), 10) LIKE '%' || :phoneDigits || '%') " +
           "  OR (:tgQuery <> '' AND " +
           "      LOWER(REPLACE(COALESCE(p.telegram_username, ''), '@', '')) LIKE LOWER('%' || :tgQuery || '%'))) " +
           "ORDER BY p.nombre, p.apellido " +
           "LIMIT 15",
           nativeQuery = true)
    List<PlayerPadel> searchPartnerCandidates(@Param("query") String query,
                                              @Param("tournamentId") Long tournamentId,
                                              @Param("excludeId") Long excludeId,
                                              @Param("phoneDigits") String phoneDigits,
                                              @Param("tgQuery") String tgQuery);

    // Серверная защита от дублей при создании партнёра — сравнение по последним 10 цифрам
    // телефона без разделителей (тот же приём нормализации, что searchPartnerCandidates/
    // PlayerService.extractPhoneDigits и PlayerDuplicatesAuditService), в отличие
    // от точного совпадения строки у findByTelefono.
    @Query(value = "SELECT p.* FROM player_padel_db p WHERE p.telefono IS NOT NULL AND p.telefono <> '' " +
           "AND RIGHT(regexp_replace(p.telefono, '\\D', '', 'g'), 10) = :phoneDigits LIMIT 1",
           nativeQuery = true)
    Optional<PlayerPadel> findByNormalizedTelefono(@Param("phoneDigits") String phoneDigits);

    // Аналогично для Telegram — без учёта регистра и лидирующего '@' с обеих сторон:
    // в базе есть партнёры, сохранённые без '@' (до нормализации при сохранении, см.
    // DoubleTournamentRegistrationService.buildGuestPartnerAccount), а самостоятельно
    // зарегистрированный игрок — всегда с '@' (PlayerContactController.updateContact).
    @Query(value = "SELECT p.* FROM player_padel_db p WHERE p.telegram_username IS NOT NULL " +
           "AND LOWER(REPLACE(p.telegram_username, '@', '')) = LOWER(:handle) LIMIT 1",
           nativeQuery = true)
    Optional<PlayerPadel> findByNormalizedTelegramUsername(@Param("handle") String handle);

    // pg_advisory_xact_lock — лок по хэшу произвольной строки, снимается
    // автоматически в конце транзакции вызывающего метода (все точки входа, создающие
    // партнёра, уже @Transactional). Защищает проверку-потом-создание партнёра от гонки
    // параллельных запросов с одинаковым телефоном/Telegram без жёсткого unique-индекса
    // на телефон (который бы упал на уже существующих в проде дублях).
    @Query(value = "SELECT pg_advisory_xact_lock(hashtext(:key))", nativeQuery = true)
    void acquireContactLock(@Param("key") String key);

    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM player_padel_db p
              WHERE lower(unaccent(regexp_replace(trim(concat_ws(' ', p.nombre, p.apellido)), '\\s+', ' ', 'g'))) = :name)
            """, nativeQuery = true)
    boolean existsByHistoricalGuestName(@Param("name") String name);

    @Query(value = "SELECT lower(unaccent(:name))", nativeQuery = true)
    String normalizeHistoricalGuestName(@Param("name") String name);

    // Поиск активных игроков по имени/фамилии/телефону/email для формы «Добавить команду»
    // Team Playoff — в отличие от searchPartnerCandidates, не исключает игроков с уже
    // активной регистрацией на турнир (и не требует tournamentId), а также ищет
    // по телефону.
    @Query("SELECT p FROM PlayerPadel p WHERE p.activo = true " +
           "AND (LOWER(p.nombre) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "  OR LOWER(p.apellido) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "  OR LOWER(CONCAT(p.nombre, ' ', p.apellido)) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "  OR LOWER(p.email) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "  OR p.telefono LIKE CONCAT('%', :query, '%')) " +
           "ORDER BY p.nombre, p.apellido")
    List<PlayerPadel> searchActivePlayers(@Param("query") String query, Pageable pageable);
}
