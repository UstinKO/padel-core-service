package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.tournament.TournamentEmailReminders;
import com.padle.core.application.tournament.TournamentEmailReminders.Candidate;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Email-напоминания за 5 часов до начала парных турниров (Modalidad.DOBLES).
 * Дедуп — персистентный (Tournament.pairReminderSentAt), в отличие от
 * TelegramReminderScheduler.sendTomorrowReminders (in-memory) — переживает рестарт/деплой
 * и не сбрасывается редактированием турнира.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PairTournamentReminderScheduler {

    private final TournamentEmailReminders reminders;
    private final InternalClubReadPort clubReads;
    private final EmailService emailService;

    @Scheduled(cron = "0 0/30 * * * *")
    @Transactional
    public void sendPairTournamentReminders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStart = now.plusHours(4).plusMinutes(45);
        LocalDateTime windowEnd = now.plusHours(5).plusMinutes(15);

        var upcoming = reminders.pairCandidates(windowStart, windowEnd);

        if (upcoming.isEmpty()) {
            return;
        }

        log.info("Отправка email-напоминаний за 5 часов до парного турнира: {} турниров", upcoming.size());

        for (Candidate tournament : upcoming) {
            try {
                sendReminderForTournament(tournament);
            } catch (RuntimeException e) {
                log.error("Ошибка при отправке email-напоминания для турнира {}: {}",
                        tournament.id(), e.getMessage(), e);
            } finally {
                // Помечаем турнир обработанным в любом случае (в т.ч. без CONFIRMED-игроков) —
                // защита от дублей приоритетнее повторной попытки после частичной ошибки.
                reminders.markPairSent(tournament.id(), LocalDateTime.now());
            }
        }
    }

    private void sendReminderForTournament(Candidate tournament) {
        var club = clubReads.findById(tournament.clubId());
        String clubName = club.map(ClubDetails::name).orElse("el club");
        String direccion = club.isPresent() ? club.orElseThrow().address() : "";
        String hora = tournament.startTime().format(DateTimeFormatter.ofPattern("HH:mm"));

        var confirmed = reminders.confirmedRecipients(tournament.id());

        int sent = 0;
        for (var registration : confirmed) {
            var player = registration.player();
            if (player.isGuestAccount()) {
                GuestPartnerNotice.forward(emailService, player, registration.partner(),
                        registration.pairBookedBy(), registration.mainPlayerId(),
                        tournament.name(), GuestPartnerNotice.Kind.REMINDER);
                continue;
            }
            String email = player.email();
            if (email == null || email.isBlank()) {
                log.warn("Игрок {} без email — пропускаем напоминание о турнире {}",
                        player.id(), tournament.id());
                continue;
            }
            emailService.sendPairTournamentReminderEmail(
                    email,
                    player.nombre(),
                    clubName,
                    direccion,
                    hora,
                    tournament.id(),
                    tournament.type() == TournamentType.AMERICANO_TEAMS,
                    player.locale());
            sent++;
        }
        log.info("Напоминание для турнира {}: письмо отправлено {} из {} подтверждённых игроков",
                tournament.id(), sent, confirmed.size());
    }
}
