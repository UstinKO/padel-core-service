package com.padle.core.web.testtournament;

import com.padle.core.application.diagnostics.RequestCorrelation;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
class TestRegistrationMessages implements TestRegistrationFeedback {
    private final MessageSource messages;

    @Override
    public String message(String code) {
        return messages.getMessage("admin.manual_registration." + code, null, LocaleContextHolder.getLocale());
    }

    @Override
    public String reportFailure(long tournamentId, Throwable cause, @Nullable String sqlState) {
        String requestId = Objects.requireNonNullElseGet(MDC.get(RequestCorrelation.MDC_KEY),
                () -> UUID.randomUUID().toString().substring(0, 8));
        log.error("Ручная регистрация не сохранена: tournamentId={}, requestId={}, type={}, sqlState={}",
                tournamentId, requestId, cause.getClass().getSimpleName(), sqlState);
        return requestId;
    }
}
