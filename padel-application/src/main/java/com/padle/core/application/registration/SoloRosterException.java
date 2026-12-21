package com.padle.core.application.registration;

public class SoloRosterException extends RuntimeException {
    private final Object[] arguments;
    public SoloRosterException(String key, Object... arguments) {
        super(key);
        this.arguments = arguments.clone();
    }
    public Object[] arguments() { return arguments.clone(); }
}
