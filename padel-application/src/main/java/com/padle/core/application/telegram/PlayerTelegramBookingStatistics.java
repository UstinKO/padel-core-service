package com.padle.core.application.telegram;

import com.padle.core.application.registration.RegistrationStatus;
import java.time.Instant;

public interface PlayerTelegramBookingStatistics {
    void created(Created entry);

    Statistics statistics(Instant asOf);

    record Created(long registrationId, long cancellationVersion, long playerId, RegistrationStatus status) {
        public Created {
            if (registrationId <= 0 || playerId <= 0 || cancellationVersion < 0
                    || (status != RegistrationStatus.CONFIRMED && status != RegistrationStatus.WAITLIST)) {
                throw new IllegalArgumentException("Неверный факт записи через бота");
            }
        }
    }

    record Counts(long registrations, long players, long mainDraw, long waitlist) {}

    record Statistics(Instant asOf, String timeZone, Counts today, Counts last7Days,
                      Counts last30Days, Counts allTime) {}
}
