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
 * Email-напоминания за 5 часов до начала индивидуальных турниров (AMERICANO, KING_OF_COURT)
 * и Cancha Abierta — с разным текстом письма для каждой группы.
 * Дедуп — персистентный (Tournament.startReminderSentAt), по образцу
 * PairTournamentReminderScheduler.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IndividualTournamentReminderScheduler {

    private final TournamentEmailReminders reminders;
    private final InternalClubReadPort clubReads;
    private final EmailService emailService;

    @Scheduled(cron = "0 0/30 * * * *")
    @Transactional
    public void sendIndividualTournamentReminders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStart = now.plusHours(4).plusMinutes(45);
        LocalDateTime windowEnd = now.plusHours(5).plusMinutes(15);

        var upcoming = reminders.individualCandidates(windowStart, windowEnd);

        if (upcoming.isEmpty()) {
            return;
        }

        log.info("Отправка email-напоминаний за 5 часов до индивидуального турнира / Cancha Abierta: {} турниров",
                upcoming.size());

        for (Candidate tournament : upcoming) {
            try {
                sendReminderForTournament(tournament);
            } catch (RuntimeException e) {
                log.error("Ошибка при отправке email-напоминания для турнира {}: {}",
                        tournament.id(), e.getMessage(), e);
            } finally {
                // Помечаем турнир обработанным в любом случае (в т.ч. без CONFIRMED-игроков) —
                // защита от дублей приоритетнее повторной попытки после частичной ошибки.
                reminders.markIndividualSent(tournament.id(), LocalDateTime.now());
            }
        }
    }

    private void sendReminderForTournament(Candidate tournament) {
        var club = clubReads.findById(tournament.clubId());
        String clubName = club.map(ClubDetails::name).orElse("el club");
        String direccion = club.isPresent() ? club.orElseThrow().address() : "";
        String hora = tournament.startTime().format(DateTimeFormatter.ofPattern("HH:mm"));
        boolean canchaAbierta = tournament.type() == TournamentType.CANCHA_ABIERTA;

        var confirmed = reminders.confirmedRecipients(tournament.id());

        int sent = 0;
        for (var registration : confirmed) {
            var player = registration.player();
            String email = player.email();
            if (email == null || email.isBlank()) {
                log.warn("Игрок {} без email — пропускаем напоминание о турнире {}",
                        player.id(), tournament.id());
                continue;
            }
            if (canchaAbierta) {
                emailService.sendCanchaAbiertaReminderEmail(
                        email, player.nombre(), clubName, direccion, hora,
                        tournament.id(), player.locale());
            } else {
                emailService.sendIndividualTournamentReminderEmail(
                        email, player.nombre(), clubName, direccion, hora,
                        tournament.id(), player.locale());
            }
            sent++;
        }
        log.info("Напоминание для турнира {}: письмо отправлено {} из {} подтверждённых игроков",
                tournament.id(), sent, confirmed.size());
    }
}
