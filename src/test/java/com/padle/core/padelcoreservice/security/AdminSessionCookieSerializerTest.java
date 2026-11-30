package com.padle.core.padelcoreservice.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.CookieSerializer;

import static org.assertj.core.api.Assertions.assertThat;

class AdminSessionCookieSerializerTest {
    @Test
    void secureCookieUsesOnlyRemainingOriginalLifetime() {
        var now = Instant.parse("2026-11-29T12:00:00Z");
        var serializer = new AdminSessionCookieSerializer(Clock.fixed(now, ZoneOffset.UTC));
        var request = new MockHttpServletRequest();
        request.setSecure(true);
        request.getSession().setAttribute(AdminSessionPolicy.GRANT,
                new AdminSessionPolicy.Grant(7L, now.plusSeconds(120), "not-a-credential"));
        var response = new MockHttpServletResponse();
        serializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, "test-session"));
        assertThat(response.getHeader("Set-Cookie")).contains("JSESSIONID=", "Max-Age=120", "Secure", "HttpOnly", "SameSite=Lax");
        var logout = new MockHttpServletResponse();
        serializer.writeCookieValue(new CookieSerializer.CookieValue(request, logout, ""));
        assertThat(logout.getHeader("Set-Cookie")).contains("Max-Age=0");
    }
}
