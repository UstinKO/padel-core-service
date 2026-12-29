package com.padle.core.application.identity;

public interface PlayerNamePolicy {
    boolean enabled();

    Names create(String firstName, String lastName);

    Names change(String savedFirstName, String savedLastName, String firstName, String lastName);

    record Names(String firstName, String lastName) {}
}
