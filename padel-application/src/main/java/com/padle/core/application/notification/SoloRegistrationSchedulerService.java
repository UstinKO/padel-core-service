package com.padle.core.application.notification;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.SoloRegistrationReminders;
import java.lang.System.Logger.Level;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SoloRegistrationSchedulerService {
    private static final System.Logger LOG = System.getLogger(SoloRegistrationSchedulerService.class.getName());

    private final SoloRegistrationReminders reminders;
    private final ReminderMail emailService;
    private final InternalClubReadPort clubReads;

    private final String baseUrl;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DEADLINE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Ежечасное напоминание для турниров послезавтра по календарной дате. */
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
                LOG.log(Level.ERROR, "Error sending partner data reminder for registration {0}: {1}",
                        candidate.registrationId(), e.getMessage());
            }
        }
        if (sent > 0) {
            LOG.log(Level.INFO, "Partner data reminders sent: {0}", sent);
        }
    }

    /** Каждые пять минут обрабатываем неполные заявки в трёхчасовом окне до старта. */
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
                LOG.log(Level.ERROR, "Error sending final reminder for registration {0}: {1}", candidate.registrationId(), e.getMessage());
            }
        }
        if (sent > 0) {
            LOG.log(Level.INFO, "Partner final reminders sent: {0}", sent);
        }
    }

    private String resolveClubName(Long clubId) {
        if (clubId == null) return "";
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElse("");
    }
}
