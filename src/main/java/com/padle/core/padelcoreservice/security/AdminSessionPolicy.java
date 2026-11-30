package com.padle.core.padelcoreservice.security;

import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.padelcoreservice.model.Owner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.security.persistent-web-sessions", havingValue = "true")
public class AdminSessionPolicy {
    public static final Duration LIFETIME = Duration.ofHours(12);
    public static final String GRANT = AdminSessionPolicy.class.getName() + ".GRANT";
    private final OwnerAccounts owners;
    private final Clock clock;

    public AdminSessionPolicy(OwnerAccounts owners, Clock adminSessionClock) {
        this.owners = owners;
        this.clock = adminSessionClock;
    }

    public void begin(HttpServletRequest request, Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof Owner owner)) return;
        var session = request.getSession();
        session.setAttribute(GRANT, new Grant(owner.getId(), clock.instant().plus(LIFETIME),
                fingerprint(owner.getPassword(), owner.getRole().name(), owner.getClubId(), owner.getClubIds())));
        session.setMaxInactiveInterval(Math.toIntExact(LIFETIME.toSeconds()));
    }

    public boolean valid(HttpSession session, Owner owner) {
        if (!(session.getAttribute(GRANT) instanceof Grant grant)
                || !grant.ownerId().equals(owner.getId()) || !clock.instant().isBefore(grant.expiresAt())) return false;
        return owners.findForLogin(owner.getUsername())
                .filter(login -> Boolean.TRUE.equals(login.account().isActive()))
                .filter(login -> grant.ownerId().equals(login.account().id()))
                .filter(login -> MessageDigest.isEqual(grant.fingerprint().getBytes(StandardCharsets.US_ASCII),
                        fingerprint(login).getBytes(StandardCharsets.US_ASCII)))
                .isPresent();
    }

    private static String fingerprint(OwnerAccounts.Login login) {
        var account = login.account();
        return fingerprint(login.passwordHash(), account.role().name(), account.clubId(), account.clubIds());
    }

    private static String fingerprint(String passwordHash, String role, Long clubId, Set<Long> clubIds) {
        var data = passwordHash + "\n" + role + "\n" + clubId + "\n" + clubIds.stream().sorted().toList();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(data.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }

    public record Grant(Long ownerId, Instant expiresAt, String fingerprint) implements Serializable {
        @Override
        public String toString() { return "Grant[ownerId=" + ownerId + ", expiresAt=" + expiresAt + "]"; }
    }
}
