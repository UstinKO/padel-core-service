package com.padle.core.application.telegram;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class PlayerTelegramScheduler {
    public interface Window {
        boolean automaticEnabled();
        int confirmationHours();
        int reminderHours();
    }
    public interface Preparation { java.util.List<Long> prepare(long tournamentId); }
    public interface Notification { void send(long registrationId, boolean reminder); }
    public interface Summary { void daily(); }
    public interface Availability { boolean available(); }

    private final Window properties;
    private final Availability links;
    private final TelegramEvents tournaments;
    private final Preparation participation;
    private final Notification notifications;
    private final Summary summary;
    private final PlayerTelegramDelivery.Access access;

    public void tick() {
        if (!links.available() || !properties.automaticEnabled()) {
            return;
        }
        var today = LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"));
        var dates = IntStream.rangeClosed(-1, 4).mapToObj(today::plusDays).toList();
        var now = Instant.now();
        tournaments.activeOn(dates).stream()
                .filter(t -> access.allowsEvent(t.id()))
                .filter(TelegramEvents.Event::upcoming)
                .filter(t -> Duration.between(now, t.startsAt()).toMinutes()
                        <= properties.confirmationHours() * 60L)
                .forEach(t -> {
                    boolean reminder = Duration.between(now, t.startsAt()).toMinutes()
                            <= properties.reminderHours() * 60L;
                    participation.prepare(t.id()).forEach(id -> notifications.send(id, reminder));
                });
    }

    public void daily() {
        summary.daily();
    }
}
