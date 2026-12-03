package com.padle.core.application.telegram;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LegacyTelegramReminders {
    record Event(long id, Long clubId, String name, LocalDate date, LocalTime time) {}
    record Recipient(long playerId, String username, Long chatId) {}
    List<Event> activeOn(Collection<LocalDate> dates);
    Optional<Event> event(long id);
    List<Recipient> recipients(long eventId);
}
