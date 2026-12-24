package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.telegram.TelegramParticipationSummary.Recipient;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class TelegramOrganizerSummary implements PlayerTelegramScheduler.Summary {
    public interface Settings {
        boolean enabled();
        boolean dailySummaryEnabled();
        Long organizerOwnerId();
        Long organizerChatId();
    }

    public static final class Unavailable extends RuntimeException {}
    public static final class Forbidden extends RuntimeException {}

    private final Settings properties;
    private final PlayerTelegramApi api;
    private final OwnerAccounts owners;
    private final TelegramEvents tournaments;
    private final TelegramParticipationCoordinator participation;
    private final PlayerTelegramDelivery delivery;
    private final TelegramText messages;
    private final PlayerTelegramAccess access;

    public void forBot(long userId) {
        if (properties.enabled() && properties.organizerChatId() != null && userId == properties.organizerChatId()) {
            configuredOwner().ifPresent(owner -> send(owner, "manual:" + Instant.now().truncatedTo(ChronoUnit.MINUTES)));
        }
    }

    public void manual(long actorId) {
        if (!properties.enabled() || !api.available()) {
            throw new Unavailable();
        }
        var owner = configuredOwner().filter(o -> o.id().equals(actorId))
                .orElseThrow(Forbidden::new);
        send(owner, "manual:" + Instant.now().truncatedTo(ChronoUnit.MINUTES));
    }

    public void daily() {
        if (properties.enabled() && properties.dailySummaryEnabled()) {
            configuredOwner().ifPresent(owner -> send(owner, "daily:" + LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"))));
        }
    }

    private Optional<OwnerAccount> configuredOwner() {
        return Optional.ofNullable(properties.organizerChatId()).filter(id -> id > 0)
                .flatMap(id -> Optional.ofNullable(properties.organizerOwnerId()))
                .flatMap(owners::findById).filter(OwnerAccount::isSuperAdmin).filter(OwnerAccount::isActive);
    }

    private void send(OwnerAccount owner, String cycle) {
        var today = LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"));
        var dates = IntStream.range(0, 8).mapToObj(today::plusDays).toList();
        var events = tournaments.activeOn(dates).stream()
                .filter(t -> access.allowsEvent(t.id()))
                .filter(TelegramEvents.Event::upcoming).toList();
        if (events.isEmpty()) {
            delivery.sendOnce("summary:" + cycle + ":empty", null, null, properties.organizerChatId(),
                    messages.text("summary.empty", Locale.forLanguageTag("ru")), List.of());
        }
        events.forEach(event -> {
            var summary = participation.summary(event.id(), owner);
            delivery.sendOnce("summary:" + cycle + ":" + event.id(), null, null,
                    properties.organizerChatId(), format(summary), List.of());
        });
    }

    public String format(TelegramParticipationSummary summary) {
        var rows = summary.participants();
        long confirmed = rows.stream().filter(r -> "CONFIRMED".equals(r.response())).count();
        long missing = rows.stream().filter(r -> !r.connected()).count();
        long errors = rows.stream().filter(r -> List.of("FAILED", "BLOCKED", "UNKNOWN").contains(r.delivery())).count();
        String pending = rows.stream().filter(r -> !"CONFIRMED".equals(r.response())).limit(20)
                .map(r -> r.name().substring(0, Math.min(r.name().length(), 100))).collect(Collectors.joining(", "));
        String manual = rows.stream().filter(Recipient::manualContact).limit(20)
                .map(r -> r.name().substring(0, Math.min(r.name().length(), 100))
                        + (r.preference() == PlayerTelegramConnections.Preference.WHATSAPP ? " (WhatsApp)" : ""))
                .collect(Collectors.joining(", "));
        return messages.text("summary.event", Locale.forLanguageTag("ru"), summary.name(), summary.tournamentId(),
                rows.size(), confirmed, rows.size() - confirmed, missing, errors, pending.isBlank() ? "—" : pending)
                + "\n" + messages.text("summary.manual", Locale.forLanguageTag("ru"), manual.isBlank() ? "—" : manual);
    }
}
