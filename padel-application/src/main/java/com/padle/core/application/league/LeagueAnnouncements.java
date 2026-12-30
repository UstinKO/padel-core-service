package com.padle.core.application.league;

import java.util.Optional;
import java.util.UUID;

public interface LeagueAnnouncements {
    void enqueue(UUID dayId, Destination destination, Integer league, String text, String richHtml, Photo photo);
    Optional<Dispatch> claim(Destination destination);
    void finish(long id, String state, Long messageId);

    record Destination(long chatId, Integer threadId) {}
    record Dispatch(long id, String text, String richHtml, Integer league, Photo photo) {}
    record Photo(byte[] jpeg, String caption) {}
}
