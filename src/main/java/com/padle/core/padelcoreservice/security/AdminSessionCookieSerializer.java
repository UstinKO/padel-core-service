package com.padle.core.padelcoreservice.security;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.session.web.http.DefaultCookieSerializer;

@Slf4j
public class AdminSessionCookieSerializer extends DefaultCookieSerializer {
    private static final String COOKIE_NAME = "JSESSIONID";
    private static final String REJECTION_LOGGED = AdminSessionCookieSerializer.class.getName() + ".rejectionLogged";
    // Liquibase определяет SPRING_SESSION.SESSION_ID как CHAR(36).
    private static final int MAX_SESSION_ID_LENGTH = 36;

    private final Clock clock;

    public AdminSessionCookieSerializer(Clock clock) {
        this.clock = clock;
        setCookieName(COOKIE_NAME);
        setUseBase64Encoding(true);
        setUseHttpOnlyCookie(true);
        setSameSite("Lax");
    }

    @Override
    public List<String> readCookieValues(HttpServletRequest request) {
        var cookies = request.getCookies();
        if (cookies == null) {
            return List.of();
        }

        var validIds = new ArrayList<String>();
        int undecodable = 0;
        int nonText = 0;
        int unsupported = 0;
        for (var cookie : cookies) {
            if (!COOKIE_NAME.equals(cookie.getName())) {
                continue;
            }
            String sessionId = decode(cookie.getValue());
            if (sessionId == null) {
                undecodable++;
                continue;
            }
            switch (classifyDecodedId(sessionId)) {
                case ACCEPTED -> validIds.add(sessionId);
                case NON_TEXT -> nonText++;
                case UNSUPPORTED -> unsupported++;
            }
        }

        if (undecodable + nonText + unsupported > 0 && request.getAttribute(REJECTION_LOGGED) == null) {
            request.setAttribute(REJECTION_LOGGED, true);
            log.info("Отклонены cookies веб-сессии. session_cookie_rejected requestId={} undecodable={} nonText={} unsupported={} accepted={}",
                    MDC.get(RequestIdFilter.MDC_KEY), undecodable, nonText, unsupported, validIds.size());
        }
        return validIds;
    }

    private static String decode(String encoded) {
        if (encoded == null) {
            return null;
        }
        try {
            // Декодер Spring Session на DEBUG записывает исходное значение при ошибке Base64.
            var bytes = Base64.getDecoder().decode(encoded);
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IllegalArgumentException | CharacterCodingException ignored) {
            return null;
        }
    }

    static DecodedId classifyDecodedId(String id) {
        if (id.indexOf(0) >= 0) {
            return DecodedId.NON_TEXT;
        }
        if (id.isBlank() || id.codePointCount(0, id.length()) > MAX_SESSION_ID_LENGTH) {
            return DecodedId.UNSUPPORTED;
        }
        return DecodedId.ACCEPTED;
    }

    enum DecodedId {
        ACCEPTED, NON_TEXT, UNSUPPORTED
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
