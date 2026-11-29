package com.padle.core.application.conduct.americano;

public enum AmericanoPlayerStatus {
    ACTIVE("Activo"),
    DROPPED_OUT("Abandonó"),
    DISQUALIFIED("Descalificado"),
    NO_SHOW("No se presentó");

    private final String value;

    AmericanoPlayerStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}