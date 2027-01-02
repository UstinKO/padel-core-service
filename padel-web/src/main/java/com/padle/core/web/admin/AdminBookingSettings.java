package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Input;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Publication;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.View;
import com.padle.core.padelcoreservice.model.Owner;

public interface AdminBookingSettings {
    View preview(long eventId, Input input, Owner actor);

    View publish(long eventId, Publication input, Owner actor);

    View read(long eventId, Owner actor);

    View save(long eventId, Input input, Owner actor);
}
