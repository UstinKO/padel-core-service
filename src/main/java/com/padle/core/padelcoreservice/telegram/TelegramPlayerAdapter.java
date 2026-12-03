package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.persistence.identity.PlayerPadel;

public final class TelegramPlayerAdapter {
    private TelegramPlayerAdapter() {}

    public static TelegramPlayer from(PlayerPadel player) {
        return new TelegramPlayer(player.getId(), player.getNombreCompleto(), player.isActivo(),
                player.isGuestAccount(), player.getLocale());
    }
}
