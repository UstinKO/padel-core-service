package com.padle.core.integrations.scheduling;

import com.padle.core.application.notification.IndividualTournamentReminderScheduler;
import com.padle.core.application.notification.PairTournamentReminderScheduler;
import com.padle.core.application.notification.SoloRegistrationSchedulerService;
import org.springframework.scheduling.annotation.Scheduled;

public class TournamentReminderJobs {
    private final IndividualTournamentReminderScheduler individualTournamentReminderScheduler;
    private final PairTournamentReminderScheduler pairTournamentReminderScheduler;
    private final SoloRegistrationSchedulerService soloRegistrationSchedulerService;

    public TournamentReminderJobs(IndividualTournamentReminderScheduler individualTournamentReminderScheduler,
            PairTournamentReminderScheduler pairTournamentReminderScheduler,
            SoloRegistrationSchedulerService soloRegistrationSchedulerService) {
        this.individualTournamentReminderScheduler = individualTournamentReminderScheduler;
        this.pairTournamentReminderScheduler = pairTournamentReminderScheduler;
        this.soloRegistrationSchedulerService = soloRegistrationSchedulerService;
    }

    @Scheduled(cron = "0 0/30 * * * *")
    public void sendIndividualTournamentReminders() {
        individualTournamentReminderScheduler.sendIndividualTournamentReminders();
    }

    @Scheduled(cron = "0 0/30 * * * *")
    public void sendPairTournamentReminders() {
        pairTournamentReminderScheduler.sendPairTournamentReminders();
    }

    @Scheduled(cron = "0 0 * * * *")
    public void sendPartnerDataReminders() {
        soloRegistrationSchedulerService.sendPartnerDataReminders();
    }

    @Scheduled(cron = "0 */5 * * * *")
    public void sendFinalReminders() {
        soloRegistrationSchedulerService.sendFinalReminders();
    }
}
