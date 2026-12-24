package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.web.admin.CanchaBookingSettingsController;

import com.padle.core.padelcoreservice.exception.CanchaSettingsException;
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
@RestControllerAdvice(assignableTypes = CanchaBookingSettingsController.class)
@RequiredArgsConstructor
public class CanchaSettingsExceptionHandler {
    private final MessageSource messages;

    @ExceptionHandler(CanchaSettingsException.class)
    public ProblemDetail domain(CanchaSettingsException exception, Locale locale) {
        return problem(exception.code(), locale);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ProblemDetail invalid(Locale locale) { return problem(CanchaSettingsException.Code.INVALID, locale); }

    private ProblemDetail problem(CanchaSettingsException.Code code, Locale locale) {
        var status = code == CanchaSettingsException.Code.CONFLICT ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_ENTITY;
        var result = ProblemDetail.forStatusAndDetail(status, messages.getMessage("booking.settings.error." + code.name(), null, locale));
        result.setProperty("code", "BOOKING_SETTINGS_" + code.name());
        return result;
    }
}
