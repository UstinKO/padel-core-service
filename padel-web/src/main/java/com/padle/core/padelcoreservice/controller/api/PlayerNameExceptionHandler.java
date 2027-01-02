package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.padelcoreservice.dto.AccountFieldError;
import com.padle.core.padelcoreservice.security.AccountResponses;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class PlayerNameExceptionHandler {
    private final AccountResponses responses;

    @ExceptionHandler(PlayerNameException.class)
    public ResponseEntity<ProblemDetail> invalidName(PlayerNameException error, HttpServletRequest request) {
        var field = new AccountFieldError(error.field(), error.code(), error.getMessage());
        return ResponseEntity.unprocessableEntity().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore()).body(responses.problem(HttpStatus.UNPROCESSABLE_ENTITY,
                        "VALIDATION_ERROR", List.of(field), request));
    }
}
