package com.padle.core.padelcoreservice.exception;

public class CanchaSettingsException extends RuntimeException {
    public enum Code { INVALID, CONFLICT, UNSUPPORTED }
    private final Code code;

    public CanchaSettingsException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() { return code; }
}
