package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.identity.PlayerNameException;

import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.web.player.PlayerPairRegistration;
import com.padle.core.web.player.PlayerTournaments;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import com.padle.core.web.rating.EloPlayerPage;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Controller
@RequiredArgsConstructor
@Slf4j
public class PlayerDashboardController implements EloPlayerPage {

    private final MessageSource messageSource;
    private final PlayerTournaments tournamentService;
    private final ObjectMapper objectMapper;
    private final PlayerPairRegistration doubleTournamentRegistrationService;

    @PostMapping("/players/tournaments/{tournamentId}/cancel")
    @ResponseBody
    public ResponseEntity<?> cancelRegistration(@PathVariable Long tournamentId,
                                                @AuthenticationPrincipal PlayerPrincipal player,
                                                @RequestParam(required = false) String reason,
                                                @RequestHeader(value="If-Registration-Version",required=false) Long expectedVersion) {
        if (player == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Usuario no autenticado"));
        }

        log.info("Player {} cancelling registration for tournament {}", player.getId(), tournamentId);

        try {
            if (expectedVersion == null) {
                    tournamentService.cancelRegistration(tournamentId, player.getId(), reason);
                } else {
                    tournamentService.cancelRegistration(tournamentId, player.getId(), reason, expectedVersion);
                }

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "Inscripción cancelada exitosamente");

            return ResponseEntity.ok(response);
        } catch (TournamentRegistrationException | ResourceNotFoundException e) {
            // Штатный отказ по бизнес-правилу (дедлайн отмены прошёл, уже отменено,
            // регистрация не найдена) — не системная ошибка, INFO вместо ERROR, чтобы не
            // засорять Telegram-алерты обычным пользовательским флоу.
            log.info("Cancellation rejected for player {} on tournament {}: {}",
                    player.getId(), tournamentId, e.getMessage());
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(response);
        } catch (PlayerNameException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Ошибка отмены участия: type={}",e.getClass().getSimpleName());
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", messageSource.getMessage("registration.cancel.failure",null,LocaleContextHolder.getLocale()));
            return ResponseEntity.badRequest().body(response);
        }
    }

    @PostMapping("/players/tournaments/{tournamentId}/cancel-double")
    @ResponseBody
    public ResponseEntity<?> cancelDoubleRegistration(@PathVariable Long tournamentId,
                                                      @AuthenticationPrincipal PlayerPrincipal player,
                                                      @RequestParam String option,
                                                      @RequestParam(required = false) String reason,
                                                      @RequestParam(required = false) String replaceData,
                                                @RequestHeader(value="If-Registration-Version",required=false) Long expectedVersion) {
        if (player == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Usuario no autenticado"));
        }

        log.info("Player {} cancelling double registration for tournament {} with option: {}",
                player.getId(), tournamentId, option);

        try {
            Map<String, Object> response = new HashMap<>();

            // Получаем информацию о регистрации
            TournamentRegistrationDto registration = tournamentService.getRegistration(tournamentId, player.getId())
                    .orElseThrow(() -> new TournamentRegistrationException("Registro no encontrado"));

            // Проверяем, зарегистрирован ли партнер
            boolean isPartnerRegistered = registration.getPartnerId() != null;

            if ("self".equals(option)) {
                // Отмена только себя - доступно только если партнер зарегистрирован
                if (!isPartnerRegistered) {
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "No puedes cancelar solo tu inscripción porque tu compañero no está registrado en el sistema. Debes cancelar toda la pareja."));
                }

                if (expectedVersion == null) {
                    tournamentService.cancelRegistration(tournamentId, player.getId(), reason);
                } else {
                    tournamentService.cancelRegistration(tournamentId, player.getId(), reason, expectedVersion);
                }
                response.put("success", true);
                response.put("message", "Tu inscripción ha sido cancelada. Tu compañero sigue inscrito.");

            } else if ("full".equals(option)) {
                // Отмена всей пары - доступно всегда
                if (expectedVersion == null) {
                    tournamentService.cancelPairRegistration(tournamentId, player.getId(), reason);
                } else {
                    tournamentService.cancelPairRegistration(tournamentId, player.getId(), reason, expectedVersion);
                }
                response.put("success", true);
                response.put("message", "La inscripción de toda la pareja ha sido cancelada.");

            } else if ("replace".equals(option)) {
                // Замена себя другим игроком - доступно только если партнер зарегистрирован
                if (!isPartnerRegistered) {
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "No puedes reemplazarte porque tu compañero no está registrado en el sistema. Debes cancelar toda la pareja."));
                }

                if (replaceData == null || replaceData.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "Datos del nuevo jugador no proporcionados"));
                }

                // Парсим данные нового игрока
                Map<String, String> newPlayerData = objectMapper.readValue(replaceData, new tools.jackson.core.type.TypeReference<Map<String, String>>(){});

                // Создаем PartnerRegistrationDto из полученных данных
                PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
                partnerDto.setNombre(newPlayerData.get("firstName"));
                partnerDto.setApellido(newPlayerData.get("lastName"));
                partnerDto.setTelefono(newPlayerData.get("phone"));
                partnerDto.setEmail(newPlayerData.get("email"));

                // Получаем DTO турнира
                TournamentDto tournamentDto = tournamentService.getTournamentDtoById(tournamentId)
                        .orElseThrow(() -> new RuntimeException("Torneo no encontrado"));

                // Вызываем метод замены
                doubleTournamentRegistrationService.replacePlayerInPair(tournamentDto, player.getId(), partnerDto, reason);

                response.put("success", true);
                response.put("message", "Has sido reemplazado exitosamente. El nuevo jugador recibirá una invitación.");

            } else {
                return ResponseEntity.badRequest().body(Map.of("success", false,
                        "message", "Opción no válida"));
            }

            return ResponseEntity.ok(response);

        } catch (TournamentRegistrationException | ResourceNotFoundException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (PlayerNameException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Ошибка отмены парной заявки: type={}",e.getClass().getSimpleName());
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", messageSource.getMessage("registration.cancel.failure",null,LocaleContextHolder.getLocale()));
            return ResponseEntity.badRequest().body(response);
        }
    }

    @GetMapping("/players/tournaments/{tournamentId}/my-registration")
    @ResponseBody
    public ResponseEntity<?> getMyRegistration(@PathVariable Long tournamentId,
                                               @AuthenticationPrincipal PlayerPrincipal player) {
        if (player == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Usuario no autenticado"));
        }

        Optional<TournamentRegistrationDto> registration = tournamentService.getRegistration(tournamentId, player.getId());

        if (registration.isEmpty()) {
            return ResponseEntity.ok(Map.of("registered", false));
        }

        TournamentRegistrationDto dto = registration.get();
        Map<String, Object> response = new HashMap<>();
        response.put("registered", true);
        response.put("partnerId", dto.getPartnerId());
        response.put("partnerFirstName", dto.getPartnerNombre());
        response.put("partnerLastName", dto.getPartnerApellido());
        response.put("hasRegisteredPartner", dto.getPartnerId() != null);
        // Статус/позиция/дата своей регистрации — нужны клиенту 1Padel.App для парной записи
        // без второго запроса; контакты партнёра по-прежнему не публикуются.
        response.put("registrationId", dto.getId());
        response.put("cancellationVersion", dto.getCancellationVersion());
        response.put("status", dto.getStatus());
        response.put("waitlistPosition", dto.getWaitlistPosition());
        response.put("registrationDate", dto.getRegistrationDate());
        response.put("isDoubleRegistration", dto.getIsDoubleRegistration());
        response.put("canReplacePartner", dto.getPartnerId() != null
                && doubleTournamentRegistrationService.canReplaceCurrentPartner(tournamentId, player.getId()));
        response.put("replacementNeeded", dto.getPartnerId() == null && player.getId().equals(dto.getMainPlayerId())
                && (dto.getStatus() == RegistrationStatus.CONFIRMED || dto.getStatus() == RegistrationStatus.WAITLIST));

        return ResponseEntity.ok(response);
    }
}
