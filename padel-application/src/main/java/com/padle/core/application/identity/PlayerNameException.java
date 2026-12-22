package com.padle.core.application.identity;

/** Бизнес-ошибка: JPA не должна переводить её в InvalidDataAccessApiUsageException. */
public final class PlayerNameException extends RuntimeException {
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
