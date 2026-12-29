package com.padle.core.padelcoreservice.league;

import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.Duration;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Component
public class LeagueTelegramIdentity {
    private static final Duration MAX_AGE = Duration.ofMinutes(5);
    private static final Duration SESSION_AGE = Duration.ofHours(2);
    private static final String ISSUER = "1padel.league.telegram";
    public static final String HEADER = "X-League-Telegram-Session";
    private final PlayerTelegramProperties telegram;
    private final ObjectMapper json;

    public LeagueTelegramIdentity(PlayerTelegramProperties telegram, ObjectMapper json) {
        this.telegram = telegram;
        this.json = json;
    }

    public Optional<SessionLaunch> start(String data, Instant now) {
        return verifiedUser(data, now).map(user -> {
            String token = Jwts.builder().issuer(ISSUER).subject(Long.toString(user.id()))
                    .issuedAt(Date.from(now)).expiration(Date.from(now.plus(SESSION_AGE)))
                    .signWith(sessionKey()).compact();
            return new SessionLaunch(user, token);
        });
    }

    public Optional<Long> user(String token) {
        if (token == null || token.length() > 2048 || telegram.botToken() == null || telegram.botToken().isBlank()) {
            return Optional.empty();
        }
        try {
            var claims = Jwts.parser().verifyWith(sessionKey()).requireIssuer(ISSUER).build()
                    .parseSignedClaims(token).getPayload();
            long userId = Long.parseLong(claims.getSubject());
            return userId > 0 && claims.getExpiration() != null ? Optional.of(userId) : Optional.empty();
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private SecretKey sessionKey() {
        return Keys.hmacShaKeyFor(hmac(telegram.botToken().getBytes(StandardCharsets.UTF_8), ISSUER));
    }

    private Optional<VerifiedUser> verifiedUser(String data, Instant now) {
        if (data == null || data.length() > 8192 || telegram.botToken() == null || telegram.botToken().isBlank()) {
            return Optional.empty();
        }
        try {
            var fields = new TreeMap<String, String>();
            for (String pair : data.split("&", -1)) {
                int separator = pair.indexOf('=');
                if (separator < 1 || fields.putIfAbsent(decode(pair.substring(0, separator)),
                        decode(pair.substring(separator + 1))) != null) {
                    return Optional.empty();
                }
            }
            String hash = fields.remove("hash");
            if (hash == null || hash.length() != 64 || !validHash(fields, hash)) {
                return Optional.empty();
            }
            Instant issued = Instant.ofEpochSecond(Long.parseLong(fields.get("auth_date")));
            if (issued.isBefore(now.minus(MAX_AGE)) || issued.isAfter(now.plusSeconds(30))) {
                return Optional.empty();
            }
            String user = fields.get("user");
            if (user == null) {
                return Optional.empty();
            }
            var from = json.readTree(user);
            var id = from.path("id");
            if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong() <= 0) {
                return Optional.empty();
            }
            var username = from.path("username");
            return Optional.of(new VerifiedUser(id.asLong(), username.isTextual() ? username.asText() : null));
        } catch (IllegalArgumentException | DateTimeException | tools.jackson.core.JacksonException exception) {
            return Optional.empty();
        }
    }

    public record VerifiedUser(long id, String username) {}

    public record SessionLaunch(VerifiedUser user, String token) {
        @Override
        public String toString() {
            return "SessionLaunch[token=redacted]";
        }
    }

    private boolean validHash(TreeMap<String, String> fields, String hash) {
        String signed = fields.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("\n"));
        byte[] key = hmac("WebAppData".getBytes(StandardCharsets.UTF_8), telegram.botToken());
        return MessageDigest.isEqual(HexFormat.of().parseHex(hash), hmac(key, signed));
    }

    private static byte[] hmac(byte[] key, String text) {
        try {
            var algorithm = Mac.getInstance("HmacSHA256");
            algorithm.init(new SecretKeySpec(key, "HmacSHA256"));
            return algorithm.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Не удалось проверить данные запуска Telegram", exception);
        }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
