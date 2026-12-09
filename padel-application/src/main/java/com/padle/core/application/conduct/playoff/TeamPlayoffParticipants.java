package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;

public interface TeamPlayoffParticipants {
    Participant resolveGuest(String firstName, String lastName, String phone);
    Participant createHistoricalGuest(String firstName, String lastName);
}
