package com.padle.core.padelcoreservice.exception;

import org.springframework.http.HttpStatus;

public class CanchaSiteBookingException extends RuntimeException {
    public enum Code { CHANGED, UNAVAILABLE }
    private final Code code;

    public CanchaSiteBookingException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() { return code; }
    public HttpStatus status() { return code == Code.CHANGED ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_ENTITY; }
    public String messageKey() { return code == Code.CHANGED ? "registration.pricing.changed" : "registration.pricing.unavailable"; }
}
