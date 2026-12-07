package com.padle.core.application.telegram;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TelegramCampaignStore {
    record TextVersions(String es, String ru, String en) {}

    record Header(UUID id, long ownerId, Long tournamentId, String author, String text, String kind,
                  String state, String fingerprint, OffsetDateTime createdAt, OffsetDateTime expiresAt,
                  TextVersions texts) {}

    record NewCampaign(long ownerId, String author, Long tournamentId, UUID requestId, String fingerprint,
                       String text, String kind, UUID sourceId, TextVersions texts) {}

    record Creation(Header header, boolean created) {}

    record Link(long playerId, long chatId, OffsetDateTime connectedAt) {}

    record NewRecipient(long playerId, String name, String category, String groups, Link link,
                        String state, String reason, String language, String text) {}

    record Dispatch(UUID campaignId, long playerId, int attempt) {
        public String key() {
            return "campaign:" + campaignId + ":" + playerId + ":" + attempt;
        }
    }

    record StoredRecipient(long playerId, String name, String category, String groups, Long chatId,
                           OffsetDateTime connectedAt, String state, String reason, int attempt, String language,
                           String text) {}

    Optional<Header> find(UUID id);
    /** Блокирует заголовок до завершения транзакции вызывающего сценария. */
    Optional<Header> lock(UUID id);
    Optional<Header> byRequest(long ownerId, UUID requestId);
    Creation create(NewCampaign campaign);
    void add(UUID id, NewRecipient recipient);
    Optional<Link> connection(long playerId);
    List<StoredRecipient> rows(UUID id);
    List<Header> history(Long tournamentId, int page);
    void queue(UUID id);
    boolean action(UUID id, UUID requestId);
    void retry(UUID id);
    void result(UUID id, long playerId, String state, String reason);
    /** Фиксирует захват и номер попытки в отдельной транзакции. */
    Optional<Dispatch> claim();
    void uncertain(Dispatch dispatch);
    void recover();
    void finishCampaigns();
}
