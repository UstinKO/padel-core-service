package com.padle.core.application.telegram;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlayerTelegramDeliveryStore {
    record Outcome(String state, Long messageId) {}
    record Delivery(UUID id, String key, long registrationId, String state) {}

    Optional<Outcome> deliveryResult(String key);
    boolean claim(String key, Long tournamentId, Long registrationId, long chatId);
    void finish(String key, Outcome result);
    List<Delivery> deliveries(long tournamentId);
    boolean acquirePoll(UUID lease);
    long offset();
    boolean advance(UUID lease, long offset);
    void release(UUID lease);
}
