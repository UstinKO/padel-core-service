package com.padle.core.padelcoreservice.controller.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.exception.ClaimPhoneInUseException;
import com.padle.core.padelcoreservice.exception.ContactValidationException;
import com.padle.core.padelcoreservice.service.PlayerContactService;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import com.padle.core.padelcoreservice.service.PlayerService;
import com.padle.core.padelcoreservice.service.TournamentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/players")
@RequiredArgsConstructor
@Slf4j
public class PlayerContactController {

    private final PlayerService playerService;
    private final TournamentService tournamentService;
    private final PlayerProfiles profiles;
    private final PlayerContactService contacts;
    private final MessageSource messages;

    /** Сохраняет обязательный телефон и необязательный Telegram перед записью. */
    @PatchMapping("/me/contact")
    public ResponseEntity<ContactResponse> updateContact(
            @RequestBody UpdateContactRequest request, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return contactError(401, "SIGN_IN_REQUIRED", "");
        }
        var player = SecurityUtils.playerPrincipal(authentication.getPrincipal())
                .map(PlayerPrincipal::getId).flatMap(profiles::findById);
        if (player.isEmpty()) {
            return contactError(401, "SIGN_IN_REQUIRED", "");
        }
        try {
            var contact = contacts.update(player.orElseThrow().id(), request.telefono(), request.phoneCountry(), request.telegramUsername());
            return ResponseEntity.ok(new ContactResponse(true, "", "", message("SAVED"),
                    contact.telefono(), contact.telegramUsername()));
        } catch (ContactValidationException e) {
            return contactError(400, e.code(), e.field());
        } catch (ClaimPhoneInUseException e) {
            return contactError(409, "PHONE_IN_USE", "telefono");
        } catch (DataIntegrityViolationException e) {
            return contactError(409, "CONTACT_IN_USE", "");
        }
    }

    private ResponseEntity<ContactResponse> contactError(int status, String code, String field) {
        return ResponseEntity.status(status).body(new ContactResponse(false, code, field, message(code), "", ""));
    }

    private String message(String code) {
        return messages.getMessage("contact.validation." + code, null, LocaleContextHolder.getLocale());
    }

    public record UpdateContactRequest(String telefono, String phoneCountry, String telegramUsername) {}
    public record ContactResponse(boolean success, String code, String field, String message,
                                  String telefono, String telegramUsername) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContactStatus(boolean hasContact, Boolean hasPhone, Boolean hasTelegram,
                                String telefono, String telegramUsername) {}

    /**
     * Проверяет, есть ли у текущего игрока контактные данные.
     * Фронт вызывает это перед показом кнопки регистрации на турнир.
     */
    @GetMapping("/me/contact-status")
    public ResponseEntity<ContactStatus> getContactStatus(Authentication authentication) {

        if (authentication == null || !authentication.isAuthenticated()) {
            return contactStatusSignInRequired();
        }

        return SecurityUtils.playerPrincipal(authentication.getPrincipal())
                .map(PlayerPrincipal::getId)
                .flatMap(profiles::findById)
                .map(player -> {
                    var phone = Objects.requireNonNullElse(player.telefono(), "");
                    var telegram = Objects.requireNonNullElse(player.telegramUsername(), "");
                    return new ContactStatus(player.hasValidContact(), !phone.isBlank(), !telegram.isBlank(), phone, telegram);
                })
                .map(ResponseEntity::ok)
                .orElseGet(this::contactStatusSignInRequired);
    }

    private ResponseEntity<ContactStatus> contactStatusSignInRequired() {
        return ResponseEntity.status(401).body(new ContactStatus(false, null, null, null, null));
    }

    /**
     * «Мои мероприятия» для клиента 1Padel.App — только чтение: предстоящие турниры
     * со статусом/позицией в листе ожидания собственной регистрации, и история.
     * Индивидуальная запись и отмена — внутри приложения через
     * {@code POST /players/tournaments/{id}/register|cancel}; парная регистрация/отмена
     * ({@code .../cancel-double}) — только через сайт.
     */
    @GetMapping("/me/tournaments")
    public ResponseEntity<?> getMyTournaments(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "No autenticado"));
        }

        PlayerPrincipal player = SecurityUtils.playerPrincipal(authentication.getPrincipal()).orElse(null);
        if (player == null) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", "Solo disponible para jugadores"));
        }

        TournamentService.PlayerTournamentsOverview overview = tournamentService.getMyTournamentsOverview(player.getId());
        return ResponseEntity.ok(Map.of(
                "upcoming", overview.upcoming(),
                "historical", overview.historical()
        ));
    }

    @GetMapping("/search")
    public ResponseEntity<List<PlayerResponseDto>> searchPartners(
            @RequestParam String query,
            @RequestParam Long tournamentId,
            Authentication authentication) {

        if (query == null || query.trim().length() < 2) {
            return ResponseEntity.ok(List.of());
        }

        Long excludeId = SecurityUtils.playerPrincipal(authentication.getPrincipal())
                .map(PlayerPrincipal::getId).orElse(-1L);

        return ResponseEntity.ok(
                playerService.searchPartnerCandidates(query.trim(), tournamentId, excludeId)
        );
    }

}
