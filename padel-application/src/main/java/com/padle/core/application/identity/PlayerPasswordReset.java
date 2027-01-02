package com.padle.core.application.identity;


import com.padle.core.application.identity.PlayerProfiles.Profile;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerPasswordReset {
    public interface Delivery {
        void send(Profile player, String token, Optional<String> destination);
    }

    private final PlayerProfiles players;
    private final PasswordResetTokens tokens;
    private final java.util.function.Function<String, String> encodePassword;
    private final Delivery delivery;
    private static final int TOKEN_EXPIRATION_HOURS = 24;

    @Transactional
    public boolean requestPasswordReset(String email) {
        return requestPasswordReset(email, Optional.empty());
    }

    @Transactional
    public boolean requestPasswordReset(String email, Optional<String> destination) {
        players.findByEmail(email).filter(this::canResetPassword).ifPresent(player -> {
            tokens.revokeForPlayer(player.id());
            String token = UUID.randomUUID().toString();
            tokens.issue(player.id(), token, LocalDateTime.now().plusHours(TOKEN_EXPIRATION_HOURS));
            delivery.send(player, token, destination);
        });
        return true;
    }

    public boolean validateToken(String token) {
        return tokens.findByToken(token).flatMap(this::eligiblePlayer).isPresent();
    }

    @Transactional
    public boolean resetPassword(String tokenValue, String password, String confirmation) {
        if (!password.equals(confirmation)) return false;
        return tokens.lockByToken(tokenValue).flatMap(token -> eligiblePlayer(token).map(player -> {
            players.updatePassword(player.id(), encodePassword.apply(password));
            tokens.markUsed(token.id());
            return true;
        })).orElse(false);
    }

    private Optional<Profile> eligiblePlayer(PasswordResetTokens.Token token) {
        if (token.used() || LocalDateTime.now().isAfter(token.expiryDate())) {
            return Optional.empty();
        }
        return players.findById(token.playerId()).filter(this::canResetPassword);
    }

    private boolean canResetPassword(Profile player) {
        return player.activo() && !players.isMerged(player.id()) && !player.isGuestAccount();
    }

    @Transactional
    public void cleanExpiredTokens() {
        tokens.deleteExpiredOrUsed(LocalDateTime.now());
    }

}
