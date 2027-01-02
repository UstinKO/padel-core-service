package com.padle.core.application.identity;

public interface PlayerProfileChanges {
    boolean existsByEmail(String email);

    boolean existsByTelegramUsername(String telegramUsername);

    boolean checkPassword(Long id, String rawPassword);

    void cambiarPassword(Long id, String nuevaPassword);

    void actualizarJugador(long id, PlayerProfiles.ProfileUpdate update);
}
