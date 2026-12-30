package com.padle.core.application.league;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LeagueOperationsStore {
    List<Booking> bookings(int league);
    Optional<Booking> booking(UUID id, boolean lock);
    Optional<Booking> dueBooking(Instant now);
    void insertBooking(Booking booking);
    void updateBooking(Booking booking);
    List<Poll> polls(int league);
    Optional<Poll> poll(UUID id, boolean lock);
    Optional<Poll> duePoll(Instant now);
    void insertPoll(Poll poll);
    void finishPoll(Poll poll);
    Optional<String> voter(int league, long telegramId);
    void vote(UUID poll, String playerRef, long telegramId, boolean join, Instant now, long updateId);
    List<String> votes(UUID poll, int league);
    List<LeagueStore.Player> rosterAt(Instant before);
    boolean messageExists(String key);
    Optional<Message> message(String key);
    void enqueue(String key, Destination destination, String text, String html, UUID action);
    void recoverMessages(Instant before);
    Optional<Message> claim();
    void finishMessage(String key, int claimedVersion, String state, Long telegramMessage);

    enum BookingState { DRAFT, ACTIVE, PAUSED, DONE }

    record Booking(UUID id, int league, String club, String court, String description,
                   Instant opens, Instant closes, Instant plays, boolean weekly, BookingState state, int version) {
        public Booking schedule(Instant open, Instant close, Instant play, BookingState status) {
            return new Booking(id, league, club, court, description, open, close, play, weekly, status, version + 1);
        }
    }

    record Poll(UUID id, Booking booking, Instant closes, Instant plays, boolean finished,
                List<String> selected, List<String> reserve, String note, int version) {}

    record Message(String key, Destination destination, String text, String html, UUID action,
                   Long telegramMessage, int version, String status) {}
}
