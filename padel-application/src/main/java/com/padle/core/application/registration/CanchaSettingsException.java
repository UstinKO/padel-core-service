package com.padle.core.application.registration;

public class CanchaSettingsException extends RuntimeException {
    public enum Code { INVALID, CONFLICT, UNSUPPORTED }
    private final Code code;

    public CanchaSettingsException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() { return code; }
}
