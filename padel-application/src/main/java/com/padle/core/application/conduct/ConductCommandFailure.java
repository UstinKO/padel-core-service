package com.padle.core.application.conduct;

/** Ошибка команды проведения, которую входной адаптер переводит в действующий контракт. */
public final class ConductCommandFailure extends RuntimeException {
    private final boolean missing;

    private ConductCommandFailure(String message, boolean missing) {
        super(message);
        this.missing = missing;
    }

    public static ConductCommandFailure rejected(String message) {
        return new ConductCommandFailure(message, false);
    }

    public static ConductCommandFailure notFound(String message) {
        return new ConductCommandFailure(message, true);
    }

    public boolean missing() {
        return missing;
    }
}
