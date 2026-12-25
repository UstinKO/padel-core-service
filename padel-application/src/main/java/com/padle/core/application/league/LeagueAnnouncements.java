package com.padle.core.application.league;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LeagueAnnouncements {
    void enqueue(UUID dayId, long chatId, List<String> messages);
    Optional<Dispatch> claim(long chatId);
    void finish(long id, String state, Long messageId);

    record Dispatch(long id, String text) {}
}
