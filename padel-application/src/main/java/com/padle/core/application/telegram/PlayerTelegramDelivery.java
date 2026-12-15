package com.padle.core.application.telegram;

import java.util.List;

public interface PlayerTelegramDelivery {
    void sendOnce(String key, Long tournamentId, Long registrationId,
                  long chatId, String text, List<List<PlayerTelegramApi.Button>> buttons);

    interface Access {
        boolean pilot();
        boolean allowsPlayer(Long playerId);
        boolean allowsEvent(Long tournamentId);
    }
}
