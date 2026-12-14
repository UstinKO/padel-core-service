package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.exception.CanchaSiteBookingException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Locale;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = CanchaSiteBookingController.class)
@RequiredArgsConstructor
public class CanchaSiteBookingExceptionHandler {
    private final MessageSource messages;

    @ExceptionHandler(CanchaSiteBookingException.class)
    public ProblemDetail domain(CanchaSiteBookingException exception, Locale locale) {
        return problem(exception.status(), "CANCHA_BOOKING_" + exception.code().name(),
                messages.getMessage(exception.messageKey(), null, locale));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ProblemDetail invalid(Locale locale) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "CANCHA_BOOKING_INVALID",
                messages.getMessage("registration.pricing.unavailable", null, locale));
    }

    @ExceptionHandler(TournamentRegistrationException.class)
    public ProblemDetail registration(TournamentRegistrationException exception) {
        return problem(HttpStatus.CONFLICT, "CANCHA_BOOKING_CHANGED", exception.getMessage());
    }

    private ProblemDetail problem(HttpStatus status, String code, String detail) {
        var result = ProblemDetail.forStatusAndDetail(status, detail);
        result.setProperty("code", code);
        return result;
    }
}
