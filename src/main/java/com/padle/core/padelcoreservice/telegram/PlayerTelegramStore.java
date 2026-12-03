package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import lombok.RequiredArgsConstructor;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class PlayerTelegramStore {
    private final PlayerTelegramDeliveryStore deliveryStore;
    private final PlayerTelegramAccess access;
    private final PlayerTelegramConnections connections;

    @Transactional(propagation = Propagation.MANDATORY)
    public void guardConnections() { connections.guardConnections(); }
    public boolean invitationDismissed(long id) { return connections.invitationDismissed(id); }
    public void invitationDismissed(long id, boolean dismissed) { connections.invitationDismissed(id, dismissed); }
    public ConnectionStatistics connectionStatistics() {
        var s = connections.connectionStatistics();
        return new ConnectionStatistics(s.registered(), s.connected(), s.notConnected(), s.whatsapp(), s.declined(), s.guests());
    }
    public ContactPreference preference(long id) { return ContactPreference.valueOf(connections.preference(id).name()); }
    public Map<Long, ContactPreference> preferences(List<Long> ids) {
        return connections.preferences(ids).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                e -> ContactPreference.valueOf(e.getValue().name())));
    }
    public void preference(long id, ContactPreference preference) {
        connections.preference(id, PlayerTelegramConnections.Preference.valueOf(preference.name()));
    }
    public Optional<Connection> connection(long id) { return connections.connection(id).map(PlayerTelegramStore::convert); }
    public Map<Long, Connection> connections(List<Long> ids) {
        return connections.connections(ids).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                e -> convert(e.getValue())));
    }
    public Optional<String> menuSession(long userId) {
        return connections.generation(userId).map(row -> PlayerTelegramLinks.hash(
                row.playerId() + ":" + row.userId() + ":" + row.linkedAt()).substring(0, 12));
    }
    public Optional<Connection> byUser(long id) { return connections.byUser(id).map(PlayerTelegramStore::convert); }
    public void token(long id, String hash, OffsetDateTime expiry, String locale) { connections.token(id, hash, expiry, locale); }
    public Optional<Long> bind(String hash, long userId, long chatId) { return connections.bind(hash, userId, chatId, access::allowsPlayer); }
    public void disconnect(long id) { connections.disconnect(id); }
    private static Connection convert(PlayerTelegramConnections.Connection c) {
        return new Connection(c.playerId(), c.userId(), c.chatId(), c.enabled());
    }
    public Optional<Result> deliveryResult(String key) {
        return deliveryStore.deliveryResult(key).map(r -> new Result(r.state(), r.messageId()));
    }
    public boolean claim(String key, Long tournamentId, Long registrationId, long chatId) {
        return deliveryStore.claim(key, tournamentId, registrationId, chatId);
    }
    public void finish(String key, Result result) {
        deliveryStore.finish(key, new PlayerTelegramDeliveryStore.Outcome(result.state(), result.messageId()));
    }
    public List<Delivery> deliveries(long tournamentId) {
        return deliveryStore.deliveries(tournamentId).stream()
                .map(d -> new Delivery(d.id(), d.key(), d.registrationId(), d.state())).toList();
    }
    public boolean acquirePoll(UUID lease) { return deliveryStore.acquirePoll(lease); }
    public long offset() { return deliveryStore.offset(); }
    public boolean advance(UUID lease, long offset) { return deliveryStore.advance(lease, offset); }
    public void release(UUID lease) { deliveryStore.release(lease); }
}
