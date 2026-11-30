package com.padle.core.application.registration;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Заявки для напоминаний. Выборка упорядочена по турниру, повторная проверка и отметка выполняются в транзакции задания. */
public interface SoloRegistrationReminders {
    record Candidate(long tournamentId, long registrationId) {}

    record PartnerData(String email, String fullName, Locale locale, String tournamentName,
                       LocalDate date, LocalDateTime deadline, Long clubId) {}

    record FinalReminder(String email, String firstName, Locale locale, String tournamentName,
                         LocalTime time, Long clubId, String actionToken) {}

    List<Candidate> partnerDataCandidates(LocalDate tournamentDay);

    List<Candidate> finalCandidates(LocalDateTime now);

    Optional<PartnerData> lockForPartnerData(Candidate candidate);

    Optional<FinalReminder> lockForFinal(Candidate candidate);

    void markPartnerDataSent(long registrationId);

    void markFinalSent(long registrationId);
}
