package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.PlayerLevelRequiredException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.logging.AlertSeverity;
import com.padle.core.padelcoreservice.logging.StructuredAlert;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.web.player.IndividualRegistrationEndpoint;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class IndividualRegistrationWebAdapter implements IndividualRegistrationEndpoint {
    private final PlayerProfiles profiles;
    private final TournamentService tournamentService;
    private final MessageSource messageSource;

    @Override
    public ResponseEntity<?> register(long tournamentId, Object principal) {
        if (!(principal instanceof PlayerPrincipal player)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Usuario no autenticado"
            ));
        }

        log.info("Player {} registering for tournament {}", player.getId(), tournamentId);

        // ПРОВЕРКА КОНТАКТОВ - возвращаем needContact, а не ошибку
        if (profiles.findById(player.getId()).filter(PlayerProfiles.Profile::hasValidContact).isEmpty()) {
            log.warn("У игрока {} не указан телефон", player.getId());
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", messageSource.getMessage("contact.validation.PHONE_REQUIRED", null, LocaleContextHolder.getLocale()),
                    "needContact", true
            ));
        }

        try {
            TournamentRegistrationDto registration = tournamentService.registerPlayer(tournamentId, player.getId());

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", registration.getStatus() == RegistrationStatus.CONFIRMED ?
                    "¡Registro confirmado!" : "Agregado a la lista de espera");
            response.put("status", registration.getStatus());
            response.put("position", registration.getPosition());
            response.put("waitlistPosition", registration.getWaitlistPosition());

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            // TournamentRegistrationException/InvalidStateException/ResourceNotFoundException —
            // ожидаемые бизнес-исключения TournamentService (повторная регистрация, турнир закрыт
            // и т.п.), не баг приложения. Здесь только классификация для алерта: перенос в
            // GlobalExceptionHandler изменил бы HTTP-статус/формат ответа.
            boolean isBusinessError = isBusinessRegistrationError(e);
            AlertSeverity severity = isBusinessError
                    ? AlertSeverity.USER_VALIDATION_ERROR
                    : AlertSeverity.APPLICATION_ERROR;

            StructuredAlert alert = StructuredAlert.of(severity, "Ошибка регистрации на турнир", "TOURNAMENT_REGISTRATION")
                    .field("Tournament ID", tournamentId)
                    .field("User ID", player.getId())
                    .field("Endpoint", "POST /players/tournaments/" + tournamentId + "/register")
                    .field("HTTP", 400)
                    .field("Error", e.getMessage());
            if (isBusinessError) {
                alert.warn(log);
            } else {
                alert.error(log, e);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", e.getMessage());
            // Уровень игрока не указан — по аналогии с needContact выше,
            // фронтенд-попап "Указать уровень" различает этот случай по флагу.
            if (e instanceof PlayerLevelRequiredException) {
                response.put("needLevel", true);
            }
            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * Известные бизнес-исключения TournamentService (повторная регистрация,
     * турнир закрыт/недоступен и т.п.) — ожидаемая ошибка пользователя/бизнес-правила,
     * не баг приложения (см. классификацию серьёзности Telegram-алерта выше).
     */
    static boolean isBusinessRegistrationError(Exception e) {
        return e instanceof TournamentRegistrationException
                || e instanceof InvalidStateException
                || e instanceof ResourceNotFoundException;
    }
}
