package com.padle.core.web.player;

import org.springframework.security.core.Authentication;

public interface PlayerEventActions {
    void withdraw(Authentication authentication, long registrationId, long version);

    void changeContactVisibility(Authentication authentication, long registrationId, long version, boolean shareContacts);
}
