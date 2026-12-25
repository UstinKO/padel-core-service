package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtApiController;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Locale;
import java.util.Map;

@RestControllerAdvice(assignableTypes = KingOfCourtApiController.class)
@RequiredArgsConstructor
class KingOfCourtReadExceptionHandler {
    private final MessageSource messages;

    @ExceptionHandler(InvalidStateException.class)
    public ResponseEntity<Map<String, String>> invalidState(InvalidStateException exception, Locale locale) {
        String message = messages.getMessage(exception.getMessage(), null, exception.getMessage(), locale);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", message));
    }
}
