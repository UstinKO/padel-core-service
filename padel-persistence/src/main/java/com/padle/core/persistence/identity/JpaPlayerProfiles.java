package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPlayerProfiles implements PlayerProfiles, PlayerContacts {

    private final PlayerRepository players;
    private final PlayerProfileMapper mapper;
    private final PlayerNamePolicy names;

    @Override
    public long countActive() {
        return players.countByActivoTrue();
    }

    @Override
    public List<Profile> findRecent(int limit) {
        return players.findTopByOrderByFechaRegistroDesc(limit).stream().map(mapper::toProfile).toList();
    }

    @Override
    public Optional<Profile> findById(Long id) {
        return players.findById(id).map(mapper::toProfile);
    }

    @Override
    public Optional<Nivel> findLevel(Long id) {
        return players.findNivelById(id);
    }

    @Override
    public Optional<Profile> findByEmail(String email) {
        return players.findByEmail(email).map(mapper::toProfile);
    }

    @Override
    public Optional<Login> findForLogin(String email) {
        return players.findByEmail(email).filter(player -> !players.existsMergedIdentity(player.getId()))
                .map(this::login);
    }

    @Override
    public Optional<Login> findCredentialsById(Long id) {
        return players.findById(id).map(this::login);
    }

    @Override
    public boolean existsActiveByIdentity(PlayerIdentity identity) {
        return players.existsUsableIdentity(identity.id(), identity.email());
    }

    @Override
    public boolean isMerged(long playerId) {
        return players.existsMergedIdentity(playerId);
    }

    @Override
    public boolean existsByEmail(String email) {
        return players.existsByEmail(email);
    }

    @Override
    public boolean existsByEmailIgnoreCase(String email) {
        return players.existsByEmailIgnoreCase(email);
    }

    @Override
    public boolean existsByTelegramUsername(String username) {
        return players.existsByTelegramUsernameIgnoreCase(username);
    }

    @Override
    @Transactional
    public Login create(NewPlayer player) {
        return login(players.save(newPlayer(player)));
    }

    @Override
    @Transactional
    public Profile createUnconfirmed(NewPlayer player) {
        var row = newPlayer(player);
        row.setEmailConfirmado(false);
        return mapper.toProfile(players.save(row));
    }

    private PlayerPadel newPlayer(NewPlayer input) {
        var checked = names.create(input.nombre(), input.apellido());
        var player = mapper.toEntity(input);
        player.setNombre(checked.firstName());
        player.setApellido(checked.lastName());
        return player;
    }

    @Override
    @Transactional
    public Optional<EmailConfirmation> confirmEmail(String code) {
        return players.findByCodigoConfirmacion(code).map(player -> {
            if (player.isEmailConfirmado()) {
                return new EmailConfirmation(mapper.toProfile(player), false);
            }
            player.confirmarEmail();
            return new EmailConfirmation(mapper.toProfile(player), true);
        });
    }

    @Override
    @Transactional
    public Login linkOAuth(Long id, String provider, LocalDateTime confirmedAt) {
        var player = players.getReferenceById(id);
        if (!player.isEmailConfirmado()) {
            player.setEmailConfirmado(true);
            player.setFechaConfirmacionEmail(confirmedAt);
        }
        if (player.getProvider() == null) {
            player.setProvider(provider);
        }
        player.setOauth2User(true);
        return login(player);
    }

    private Login login(PlayerPadel player) {
        return new Login(mapper.toProfile(player), player.getPasswordHash());
    }

    @Override
    @Transactional
    public Profile update(Long id, ProfileUpdate update) {
        var player = players.getReferenceById(id);
        updateProfile(player, update);
        return mapper.toProfile(player);
    }

    @Override
    @Transactional
    public void updateWebProfile(Long id, ProfileUpdate update) {
        var player = players.lockPlayers(List.of(id)).stream().findFirst().orElseThrow();
        updateProfile(player, update);
    }

    private void updateProfile(PlayerPadel player, ProfileUpdate update) {
        var checked = names.change(player.getNombre(), player.getApellido(), update.nombre(), update.apellido());
        mapper.update(update, player);
        player.setNombre(checked.firstName());
        player.setApellido(checked.lastName());
    }

    @Override
    @Transactional
    public boolean updateActiveLevel(Long id, Nivel nivel, LocalDateTime updatedAt) {
        return players.actualizarNivelActivo(id, nivel, updatedAt) == 1;
    }

    @Override
    @Transactional
    public void updatePassword(Long id, String passwordHash) {
        players.getReferenceById(id).setPasswordHash(passwordHash);
    }

    @Override
    public Optional<String> claimPhoneKey(String phone) {
        return players.claimPhoneKey(phone);
    }

    @Override
    @Transactional
    public void acquireContactLock(String key) {
        players.acquireContactLock(key);
    }

    @Override
    public List<Long> findActiveIdsByClaimPhoneKey(String key) {
        return players.findClaimPhoneMatches(key).stream().map(PlayerPadel::getId).toList();
    }

    @Override
    public List<Profile> findActiveProfilesByClaimPhoneKey(String key) {
        return players.findClaimPhoneMatches(key).stream().map(mapper::toProfile).toList();
    }

    @Override
    public boolean existsByPhone(String phone) {
        return players.existsByTelefono(phone);
    }

    @Override
    public Optional<Profile> findByTelefono(String phone) {
        return players.findByTelefono(phone).map(mapper::toProfile);
    }

    @Override
    public Optional<Profile> findByNormalizedTelefono(String digits) {
        return players.findByNormalizedTelefono(digits).map(mapper::toProfile);
    }

    @Override
    public Optional<Profile> findByNormalizedTelegramUsername(String handle) {
        return players.findByNormalizedTelegramUsername(handle).map(mapper::toProfile);
    }

    @Override
    public List<Profile> findRosterPhoneMatches(String phone, String digits) {
        return players.findRosterPhoneMatches(phone, digits).stream().map(mapper::toProfile).toList();
    }

    @Override
    public List<Profile> findRosterTelegramMatches(String username) {
        return players.findAllByTelegramUsernameIgnoreCaseAndActivoTrue(username)
                .stream().map(mapper::toProfile).toList();
    }

    @Override
    @Transactional
    public void updateContacts(Long id, String phone, String telegram) {
        var player = players.getReferenceById(id);
        player.setTelefono(phone);
        player.setTelegramUsername(telegram);
    }
}
