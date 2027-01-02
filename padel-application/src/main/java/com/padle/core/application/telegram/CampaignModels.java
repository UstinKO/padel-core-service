package com.padle.core.application.telegram;

import com.padle.core.application.telegram.TelegramAudienceModels.Candidate;
import com.padle.core.application.telegram.TelegramAudienceModels.Selection;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CampaignModels {
    private CampaignModels() {}
    public record Texts(String es, String ru, String en) {
        public Texts {
            es = Objects.requireNonNullElse(es, "");
            ru = Objects.requireNonNullElse(ru, "");
            en = Objects.requireNonNullElse(en, "");
        }
        public static Texts empty() { return new Texts("", "", ""); }
        public boolean localized() { return !es.isBlank() || !ru.isBlank() || !en.isBlank(); }
        public String forLanguage(String language) {
            return switch (language) { case "ru" -> ru; case "en" -> en; default -> es; };
        }
    }
    public record Prepare(UUID requestId, Selection selection, Texts texts) {
        public Prepare(UUID requestId, Selection selection) { this(requestId, selection, null); }
        public Texts versions() { return Objects.requireNonNullElseGet(texts, Texts::empty); }
    }
    public record Confirm(boolean confirmed) {}
    public record Action(UUID requestId, boolean confirmed) {}
    public record Prepared(UUID campaignId, String text, List<Candidate> recipients, List<Candidate> unavailable,
                           int selectedCount, boolean sendingAvailable, boolean canTest, OffsetDateTime expiresAt, Texts texts) {}
    public record Recipient(long playerId, String name, String state, String reason, int attempt, String language, String text) {}
    public record View(UUID id, Long tournamentId, String author, String text, String kind, String state,
                       OffsetDateTime createdAt, List<Recipient> recipients, boolean canConfirm, boolean canRetry, Texts texts) {}
    public record LanguageCount(String language, long count) {}
    public record Translated(String sourceLanguage, Texts texts, List<LanguageCount> languages) {}
}
