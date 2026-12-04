package com.padle.core.application.community;

public final class AsadoException extends RuntimeException {
    public enum Code { TELEGRAM_REQUIRED, PEOPLE_REQUIRED, PAYMENT_METHOD_REQUIRED, VERSION_CONFLICT,
        REGISTRATION_CLOSED, SIGNUP_NOT_FOUND, INVALID_PAYMENT }

    private final Code code;

    public AsadoException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() { return code; }
}
