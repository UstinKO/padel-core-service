package com.padle.core.application.telegram;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongPredicate;

public interface PlayerTelegramConnections {
    enum Preference { UNSPECIFIED, TELEGRAM, WHATSAPP }
    record Connection(long playerId, long userId, long chatId, boolean enabled) {}
    record Generation(long playerId, long userId, OffsetDateTime linkedAt) {}
    record Statistics(long registered, long connected, long notConnected, long whatsapp, long declined, long guests) {}

    void guardConnections();
    boolean invitationDismissed(long playerId);
    void invitationDismissed(long playerId, boolean dismissed);
    Statistics connectionStatistics();
    Preference preference(long playerId);
    Map<Long, Preference> preferences(List<Long> playerIds);
    void preference(long playerId, Preference preference);
    Optional<Connection> connection(long playerId);
    Map<Long, Connection> connections(List<Long> playerIds);
    Optional<Connection> byUser(long userId);
    Optional<Generation> generation(long userId);
    void token(long playerId, String hash, OffsetDateTime expiresAt, String locale);
    Optional<Long> bind(String hash, long userId, long chatId, LongPredicate allowed);
    void disconnect(long playerId);
}
