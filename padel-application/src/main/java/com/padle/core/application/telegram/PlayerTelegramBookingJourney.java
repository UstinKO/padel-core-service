package com.padle.core.application.telegram;

import java.time.Instant;
import java.util.List;

/** Наблюдаемые действия, а не предположения о намерениях игрока. */
public interface PlayerTelegramBookingJourney {
    enum Step { CATALOG, EVENT, ATTEMPT, BOOKED, OUTCOME }
    enum Reason {
        CONTACT_REQUIRED, LEVEL_REQUIRED, REGISTRATION_CLOSED, EVENT_STARTED, EVENT_UNAVAILABLE,
        CARD_CHANGED, TECHNICAL_ERROR, ALREADY_REGISTERED, PAIRS_ON_SITE, NONE
    }

    record Observation(String callbackHash, long playerId, Step step, Reason reason) {
        public Observation {
            if (callbackHash == null || !callbackHash.matches("[a-f0-9]{64}") || playerId <= 0
                    || step == null || step == Step.BOOKED || reason == null
                    || ((step == Step.OUTCOME) == (reason == Reason.NONE))) {
                throw new IllegalArgumentException("Неверное наблюдение записи через бота");
            }
        }
    }

    void observe(Observation observation);

    /** Вызывается вместе с новым фактом регистрации в той же транзакции. */
    void booked(PlayerTelegramBookingStatistics.Created entry);

    record ReasonCount(Reason reason, long players) {}
    record Counts(long catalogPlayers, long selectedPlayers, long attemptPlayers, long bookedPlayers,
                  List<ReasonCount> outcomes) {
        public Counts { outcomes = List.copyOf(outcomes); }
    }
    record Statistics(Instant asOf, String timeZone, Counts today, Counts last7Days,
                      Counts last30Days, Counts allTime) {}

    Statistics journey(Instant asOf);
}
