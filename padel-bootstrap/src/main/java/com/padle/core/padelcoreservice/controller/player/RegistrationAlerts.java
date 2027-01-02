package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.integrations.telegram.AlertSeverity;
import com.padle.core.integrations.telegram.StructuredAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class RegistrationAlerts implements IndividualRegistrationWebAdapter.Alerts {
    private static final Logger log = LoggerFactory.getLogger(IndividualRegistrationWebAdapter.class);

    @Override
    public void failed(long tournamentId, Long playerId, boolean isBusinessError, Exception e) {
        AlertSeverity severity = isBusinessError
                ? AlertSeverity.USER_VALIDATION_ERROR
                : AlertSeverity.APPLICATION_ERROR;

        StructuredAlert alert = StructuredAlert.of(severity, "Ошибка регистрации на турнир", "TOURNAMENT_REGISTRATION")
                .field("Tournament ID", tournamentId)
                .field("User ID", playerId)
                .field("Endpoint", "POST /players/tournaments/" + tournamentId + "/register")
                .field("HTTP", 400)
                .field("Error", e.getMessage());
        if (isBusinessError) {
            alert.warn(log);
        } else {
            alert.error(log, e);
        }
    }
}
