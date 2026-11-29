package com.padle.core.padelcoreservice.security;

import java.time.Clock;
import java.time.Duration;
import org.springframework.session.web.http.DefaultCookieSerializer;

public class AdminSessionCookieSerializer extends DefaultCookieSerializer {
    private final Clock clock;

    public AdminSessionCookieSerializer(Clock clock) {
        this.clock = clock;
        setCookieName("JSESSIONID");
        setUseHttpOnlyCookie(true);
        setSameSite("Lax");
    }

    @Override
    public void writeCookieValue(CookieValue value) {
        var session = value.getRequest().getSession(false);
        if (!value.getCookieValue().isEmpty() && session != null
                && session.getAttribute(AdminSessionPolicy.GRANT) instanceof AdminSessionPolicy.Grant grant) {
            value.setCookieMaxAge((int) Math.max(0, Duration.between(clock.instant(), grant.expiresAt()).toSeconds()));
        }
        super.writeCookieValue(value);
    }
}
