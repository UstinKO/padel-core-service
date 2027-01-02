package com.padle.core.application.registration;

import com.padle.core.application.registration.ParticipationRequestStore.Trigger;

public interface ParticipationReserveRequests {
    void open(long registrationId, Trigger trigger);
    void close(long registrationId);
    boolean sendsResponseEmail();
}
