package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.SoloRegistrationReminders;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Service
@RequiredArgsConstructor
@Slf4j
public class SoloRegistrationSchedulerService {

    private final SoloRegistrationReminders reminders;
    private final EmailService emailService;
    private final InternalClubReadPort clubReads;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DEADLINE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Ежечасное напоминание для турниров послезавтра по календарной дате. */
    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void sendPartnerDataReminders() {
        int sent = 0;
        for (var candidate : reminders.partnerDataCandidates(LocalDate.now().plusDays(2))) {
            try {
                var pending = reminders.lockForPartnerData(candidate);
                if (pending.isEmpty()) continue;
                var reminder = pending.get();
                emailService.sendPartnerDataReminder(reminder.email(), reminder.fullName(), reminder.tournamentName(),
                        reminder.date().format(DATE_FMT), resolveClubName(reminder.clubId()),
                        reminder.deadline().format(DEADLINE_FMT), baseUrl + "/torneo/" + candidate.tournamentId(),
                        reminder.locale());
                reminders.markPartnerDataSent(candidate.registrationId());
                sent++;
            } catch (Exception e) {
                log.error("Error sending partner data reminder for registration {}: {}",
                        candidate.registrationId(), e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("Partner data reminders sent: {}", sent);
        }
    }

    /** Каждые пять минут обрабатываем неполные заявки в трёхчасовом окне до старта. */
    @Scheduled(cron = "0 */5 * * * *")
    @Transactional
    public void sendFinalReminders() {
        int sent = 0;
        for (var candidate : reminders.finalCandidates(LocalDateTime.now())) {
            try {
                var pending = reminders.lockForFinal(candidate);
                if (pending.isEmpty()) continue;
                var reminder = pending.get();
                String time = reminder.time() == null ? "" : reminder.time().format(TIME_FMT);
                emailService.sendPartnerFinalReminderEmail(reminder.email(), reminder.firstName(),
                        reminder.tournamentName(), time, resolveClubName(reminder.clubId()),
                        baseUrl + "/torneo/" + candidate.tournamentId(),
                        baseUrl + "/reserva/accion/confirmar?token=" + reminder.actionToken(),
                        baseUrl + "/reserva/accion/cancelar?token=" + reminder.actionToken(), reminder.locale());
                reminders.markFinalSent(candidate.registrationId());
                sent++;
            } catch (Exception e) {
                log.error("Error sending final reminder for registration {}: {}", candidate.registrationId(), e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("Partner final reminders sent: {}", sent);
        }
    }

    private String resolveClubName(Long clubId) {
        if (clubId == null) return "";
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElse("");
    }
}
