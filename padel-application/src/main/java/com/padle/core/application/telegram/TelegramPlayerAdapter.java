package com.padle.core.application.telegram;

import com.padle.core.application.identity.PlayerProfiles.Profile;

public final class TelegramPlayerAdapter {
    private TelegramPlayerAdapter() {}

    public static TelegramPlayer from(Profile player) {
        return new TelegramPlayer(player.id(), player.getNombreCompleto(), player.activo(),
                player.isGuestAccount(), player.locale());
    }
}
