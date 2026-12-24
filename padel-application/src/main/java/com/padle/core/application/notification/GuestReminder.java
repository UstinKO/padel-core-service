package com.padle.core.application.notification;

import com.padle.core.application.tournament.TournamentEmailReminders.Recipient;

public interface GuestReminder {
    void forward(Recipient registration, String eventName);
}
