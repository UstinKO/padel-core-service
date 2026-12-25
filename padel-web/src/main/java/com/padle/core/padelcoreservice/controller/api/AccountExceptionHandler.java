package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.identity.PlayerAccountRules;
import com.padle.core.web.admin.AdminTelegramController;
import com.padle.core.web.admin.TelegramInvitationsController;
import com.padle.core.web.admin.GuestProfileClaimController;
import com.padle.core.padelcoreservice.dto.AccountFieldError;
import com.padle.core.application.community.AsadoException;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.application.identity.ClaimPhoneInUseException;
import com.padle.core.padelcoreservice.security.AccountResponses;
import com.padle.core.web.community.AsadoAdminController;
import com.padle.core.web.community.AsadoController;
import com.padle.core.web.player.OrganizerParticipationController;
import com.padle.core.web.player.PlayerEventOverviewController;
import com.padle.core.web.player.PlayerEventsController;
import com.padle.core.web.player.PlayerParticipationController;
import com.padle.core.web.player.PlayerProfileController;
import com.padle.core.web.player.PlayingSideController;
import com.padle.core.web.telegram.PlayerTelegramController;
import com.padle.core.web.telegram.TelegramCampaignController;
import com.padle.core.web.telegram.TelegramConnectController;
import com.padle.core.web.telegram.TelegramMessagePreviewController;
import com.padle.core.web.telegram.TelegramOnboardingController;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {AccountController.class, PlayerProfileController.class, PublicAccountConfigController.class, GuestProfileClaimController.class, OrganizerParticipationController.class, PlayerParticipationController.class,
        PlayerEventsController.class, PlayerEventOverviewController.class, AsadoController.class, AsadoAdminController.class, PlayingSideController.class, PlayerTelegramController.class, AdminTelegramController.class, TelegramMessagePreviewController.class,
        TelegramCampaignController.class, TelegramOnboardingController.class, TelegramInvitationsController.class, TelegramConnectController.class})
@RequiredArgsConstructor
public class AccountExceptionHandler {
    private final AccountResponses responses;

    @ExceptionHandler(AsadoException.class)
    public ResponseEntity<ProblemDetail> asado(AsadoException exception, HttpServletRequest request) {
        var status = switch (exception.code()) {
            case VERSION_CONFLICT, REGISTRATION_CLOSED -> HttpStatus.CONFLICT;
            case SIGNUP_NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return result(status, "ASADO_" + exception.code().name(), List.of(), request);
    }

    @ExceptionHandler(ClaimPhoneInUseException.class)
    public ResponseEntity<ProblemDetail> phoneInUse(ClaimPhoneInUseException exception, HttpServletRequest request) {
        var problem = responses.problem(HttpStatus.CONFLICT, "PHONE_IN_USE", List.of(), request);
        exception.whatsappUrl().ifPresent(url -> problem.setProperty("whatsappUrl", url));
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore()).body(problem);
    }

    @ExceptionHandler(PlayerAccountRules.Rejected.class)
    public ResponseEntity<ProblemDetail> accountRule(PlayerAccountRules.Rejected rejected, Locale locale,
                                                     HttpServletRequest request) {
        var status = rejected.fields().isEmpty() ? HttpStatus.UNAUTHORIZED : HttpStatus.UNPROCESSABLE_ENTITY;
        return account(new AccountException(status, rejected.getMessage(), rejected.fields().toArray(String[]::new)), locale, request);
    }

    @ExceptionHandler(AccountException.class)
    public ResponseEntity<ProblemDetail> account(AccountException exception, Locale locale, HttpServletRequest request) {
        return result(exception.status(), exception.fields().isEmpty() ? exception.getMessage() : "VALIDATION_ERROR",
                exception.fields().stream().map(field -> responses.field(field, exception.getMessage(), locale)).toList(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException exception, Locale locale, HttpServletRequest request) {
        var errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> responses.field(error.getField(), switch (String.valueOf(error.getCode())) {
                    case "ValidDomain", "NotDisposableEmail" -> "EMAIL_DOMAIN_INVALID";
                    case "NoBotPattern" -> "NAME_INVALID";
                    case "RequiresPhoneOrTelegram" -> "CONTACT_REQUIRED";
                    default -> "INVALID_FIELD";
                }, locale)).distinct().toList();
        return result(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", errors, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ProblemDetail> malformed(HttpServletRequest request) {
        return result(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", List.of(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> duplicate(Locale locale, HttpServletRequest request) {
        return result(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR",
                List.of(responses.field("contact", "CONTACT_DUPLICATE", locale)), request);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ProblemDetail> unavailable(HttpServletRequest request) {
        return result(HttpStatus.SERVICE_UNAVAILABLE, "ACCOUNT_UNAVAILABLE", List.of(), request);
    }

    private ResponseEntity<ProblemDetail> result(HttpStatus status, String code, List<AccountFieldError> errors, HttpServletRequest request) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore()).body(responses.problem(status, code, errors, request));
    }
}
