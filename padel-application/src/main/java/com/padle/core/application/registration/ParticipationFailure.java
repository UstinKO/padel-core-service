package com.padle.core.application.registration;

import com.padle.core.application.identity.AccountOperationRejected;

public class ParticipationFailure extends AccountOperationRejected {
    public enum Reason { NOT_FOUND, CONFLICT }

    private final Reason reason;

    public ParticipationFailure(Reason reason, String code) {
        super(code);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
