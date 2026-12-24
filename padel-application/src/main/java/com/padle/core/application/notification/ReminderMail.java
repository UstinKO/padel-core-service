package com.padle.core.application.notification;

import java.util.Locale;

public interface ReminderMail {
    void sendPartnerDataReminder(String to, String playerName, String tournamentName,
            String tournamentDate, String clubName, String deadline, String tournamentUrl, Locale locale);

    void sendPartnerFinalReminderEmail(String to, String playerName, String tournamentName,
            String timeStr, String clubName, String tournamentUrl, String confirmUrl, String declineUrl, Locale locale);

    void sendCanchaAbiertaReminderEmail(String to, String playerName, String clubName,
            String direccion, String hora, Long tournamentId, Locale locale);

    void sendIndividualTournamentReminderEmail(String to, String playerName, String clubName,
            String direccion, String hora, Long tournamentId, Locale locale);

    void sendPairTournamentReminderEmail(String to, String playerName, String clubName,
            String direccion, String hora, Long tournamentId, boolean teamAmericano, Locale locale);
}
