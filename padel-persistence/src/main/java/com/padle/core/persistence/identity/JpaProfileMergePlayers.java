package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.identity.ProfileMergePlayers;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class JpaProfileMergePlayers implements ProfileMergePlayers {
    private final PlayerRepository players;
    private final PlayerProfileMapper mapper;
    private final EntityManager entityManager;

    @Override
    public List<Profile> lockProfiles(List<Long> ids) {
        var locked = players.lockPlayers(ids);
        locked.forEach(entityManager::refresh);
        return locked.stream().map(mapper::toProfile).toList();
    }

    @Override
    public void retire(long sourceId, String passwordHash, LocalDateTime changedAt) {
        var source = players.getReferenceById(sourceId);
        replaceCredentials(source, passwordHash, changedAt);
        source.setTelefono(null);
        source.setTelegramUsername(null);
        source.setTelegramChatId(null);
        source.setActivo(false);
        players.flush();
    }

    @Override
    public void updateMergedProfile(long accountId, String phone, String telegram, PlayingSide side) {
        var account = players.getReferenceById(accountId);
        account.setPlayingSide(side);
        account.setTelefono(phone);
        account.setTelegramUsername(telegram);
    }

    @Override
    public void activate(long playerId, String email, String passwordHash, LocalDateTime changedAt) {
        var player = players.getReferenceById(playerId);
        replaceCredentials(player, passwordHash, changedAt);
        player.setEmail(email);
        player.confirmarEmail();
    }

    private void replaceCredentials(PlayerPadel player, String passwordHash, LocalDateTime changedAt) {
        player.setPasswordHash(passwordHash);
        player.setPasswordChangedAt(changedAt);
        player.setCodigoConfirmacion(null);
    }
}
