package com.padle.core.web.conduct.americano;

import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.padelcoreservice.model.Owner;

public interface AmericanoCancellation {
    void cancel(View registration, Owner owner, String reason);
}
