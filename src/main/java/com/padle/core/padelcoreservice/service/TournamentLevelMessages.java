package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerLevelRequiredException;
import com.padle.core.application.registration.TournamentLevelPolicy;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentType;
import org.springframework.context.MessageSource;

import java.util.Locale;
import java.util.stream.Collectors;

public final class TournamentLevelMessages {
    private TournamentLevelMessages() {}

    // Общая точка для TournamentService / DoubleTournamentRegistrationService — собирает
    // локализованное сообщение (MessageSource/LocaleContextHolder, как в PlayerService)
    // и бросает нужное исключение, не дублируя этот switch в каждом сервисе (DRY).
    public static void assertEligible(TournamentType tipo, Nivel categoriaNivel, Nivel playerLevel,
                                       MessageSource messageSource, Locale locale) {
        var result = TournamentLevelPolicy.evaluate(tipo, categoriaNivel, playerLevel);
        switch (result.verdict()) {
            case INVALID_CATEGORY -> throw new TournamentRegistrationException(
                    messageSource.getMessage("tournament.register.category_required", null, locale));
            case LEVEL_REQUIRED -> throw new PlayerLevelRequiredException(
                    messageSource.getMessage("tournament.register.level_required", null, locale));
            case LEVEL_MISMATCH -> {
                String allowed = result.allowedLevels().stream()
                        .map(Nivel::getDisplay)
                        .collect(Collectors.joining(", "));
                throw new TournamentRegistrationException(messageSource.getMessage(
                        "tournament.register.level_mismatch",
                        new Object[]{playerLevel.getDisplay(), categoriaNivel.getDisplay(), allowed},
                        locale));
            }
            case ALLOWED -> { /* регистрация продолжается */ }
        }
    }

}
