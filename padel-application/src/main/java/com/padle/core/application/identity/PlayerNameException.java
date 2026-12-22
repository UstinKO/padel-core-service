package com.padle.core.application.identity;

public final class PlayerNameException extends IllegalArgumentException {
    private final String field;

    public PlayerNameException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }

    public String code() {
        return "NAME_LATIN";
    }
}
