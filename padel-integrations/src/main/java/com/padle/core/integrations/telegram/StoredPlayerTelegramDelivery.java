package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Entity;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

public class StoredPlayerTelegramDelivery implements PlayerTelegramDelivery {
    private final PlayerTelegramDeliveryStore store;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramApi api;
    private final Access access;
    private final Map<Long, Long> lastSent = new HashMap<>();
    private long nextSend;

    public StoredPlayerTelegramDelivery(PlayerTelegramDeliveryStore store, PlayerTelegramConnections connections,
                                        PlayerTelegramApi api, Access access) {
        this.store = store;
        this.connections = connections;
        this.api = api;
        this.access = access;
    }

    @Override
    public void replyToPublicCommand(String key, long chatId, String text, List<List<Button>> buttons) {
        sendClaimed(key, null, null, chatId, text, buttons, List.of());
    }

    @Override
    public void sendOnce(String key, Long tournamentId, Long registrationId,
                         long chatId, String text, List<List<Button>> buttons) {
        sendOnce(key, tournamentId, registrationId, chatId, text, buttons, List.of());
    }

    @Override
    public void sendOnce(String key, Long tournamentId, Long registrationId,
                         long chatId, String text, List<List<Button>> buttons, List<Entity> entities) {
        if ((access.pilot() && connections.byUser(chatId)
                .filter(c -> access.allowsPlayer(c.playerId())).isEmpty())
                || (tournamentId != null && !access.allowsEvent(tournamentId))) {
            return;
        }
        sendClaimed(key, tournamentId, registrationId, chatId, text, buttons, entities);
    }

    private void sendClaimed(String key, Long tournamentId, Long registrationId, long chatId, String text,
                             List<List<Button>> buttons, List<Entity> entities) {
        if (!api.available() || !store.claim(key, tournamentId, registrationId, chatId)) {
            return;
        }
        var result = pacedSend(chatId, () -> entities.isEmpty() ? api.send(chatId, text, buttons)
                : api.send(chatId, text, buttons, entities));
        store.finish(key, new PlayerTelegramDeliveryStore.Outcome(result.state(), result.messageId()));
        if (result.state().equals("BLOCKED")) {
            connections.byUser(chatId).ifPresent(connection -> connections.disconnect(connection.playerId()));
        }
    }

    @Override
    public Result sendPersonal(long tournament, long player, long chat, String text, byte[] attachment) {
        return pacedSend(chat, () -> {
            if (!api.available() || !access.allowsPlayer(player) || !access.allowsEvent(tournament)
                    || connections.preference(player) == PlayerTelegramConnections.Preference.WHATSAPP
                    || connections.connection(player).filter(c -> c.enabled() && c.playerId() == player
                    && c.chatId() == chat && c.userId() == chat && chat > 0).isEmpty()) {
                return new Result("BLOCKED", null);
            }
            return attachment == null ? api.send(chat, text, List.of()) : api.sendPng(chat, text, attachment);
        });
    }

    private synchronized Result pacedSend(long chatId, java.util.function.Supplier<Result> send) {
        long now = System.nanoTime();
        long due = Math.max(nextSend, lastSent.getOrDefault(chatId, now - 1_000_000_000L) + 1_000_000_000L);
        while (due > System.nanoTime() && !Thread.currentThread().isInterrupted()) {
            LockSupport.parkNanos(due - System.nanoTime());
        }
        if (Thread.currentThread().isInterrupted()) {
            return new Result("UNKNOWN", null);
        }
        nextSend = System.nanoTime() + 100_000_000L;
        lastSent.put(chatId, System.nanoTime());
        lastSent.entrySet().removeIf(entry -> entry.getValue() < System.nanoTime() - 60_000_000_000L);
        return send.get();
    }
}
