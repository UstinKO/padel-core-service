package com.padle.core.padelcoreservice.security;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.CookieSerializer;

import static org.assertj.core.api.Assertions.assertThat;

class AdminSessionCookieSerializerTest {
    @Test
    void readPreservesSupportedIdsInOrderAndSkipsRejectedCookies() {
        var serializer = new AdminSessionCookieSerializer(Clock.systemUTC());
        var request = new MockHttpServletRequest();
        String currentId = "c502c718-fc19-411b-87dd-c82a7cdd6449";
        String legacyId = "legacy-session";
        request.setCookies(new Cookie("JSESSIONID", "not-base64!"),
                new Cookie("JSESSIONID", encoded(legacyId)),
                new Cookie("JSESSIONID", encoded(" ".repeat(3))),
                new Cookie("JSESSIONID", encoded("x".repeat(37))),
                new Cookie("other", encoded("ignored")),
                new Cookie("JSESSIONID", encoded(currentId)));

        assertThat(serializer.readCookieValues(request)).containsExactly(legacyId, currentId);
    }

    @Test
    void rejectsDecodedIdsThatCannotBeStoredInPostgresText() {
        String unsupported = "legacy" + (char) 0 + "id";
        assertThat(AdminSessionCookieSerializer.classifyDecodedId(unsupported)).isEqualTo(AdminSessionCookieSerializer.DecodedId.NON_TEXT);
        assertThat(AdminSessionCookieSerializer.classifyDecodedId("legacy-é")).isEqualTo(AdminSessionCookieSerializer.DecodedId.ACCEPTED);
    }

    private static String encoded(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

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
