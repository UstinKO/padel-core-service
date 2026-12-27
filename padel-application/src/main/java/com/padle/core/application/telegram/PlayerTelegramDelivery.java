package com.padle.core.application.telegram;

import java.util.List;

public interface PlayerTelegramDelivery {
    void replyToPublicCommand(String key, long chatId, String text, List<List<PlayerTelegramApi.Button>> buttons);

    void sendOnce(String key, Long tournamentId, Long registrationId,
                  long chatId, String text, List<List<PlayerTelegramApi.Button>> buttons);

    void sendOnce(String key, Long tournamentId, Long registrationId, long chatId, String text,
                  List<List<PlayerTelegramApi.Button>> buttons, List<PlayerTelegramApi.Entity> entities);

    interface Access {
        boolean pilot();
        boolean allowsPlayer(Long playerId);
        boolean allowsEvent(Long tournamentId);
    }
}
