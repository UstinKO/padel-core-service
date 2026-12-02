package com.padle.core.application.results;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface ResultExportSource {

    Optional<Inputs> find(long tournamentId, boolean contacts);

    record Inputs(Event event, KingRun king, List<Team> teams, List<Match> matches,
                  List<Profile> profiles, boolean hasTeamCircleRound) {}

    record Event(long id, String name, LocalDate date, LocalTime time, String timeZone,
                 String organizer, String club, String category, String format, String modality,
                 String status, boolean active, String finalOrder) {}

    record KingRun(long id, boolean finished) {}

    record Team(long id, Integer number, Long first, Long second, String guestName, String guestPhone) {}

    record Profile(long id, String firstName, String lastName, String phone, String status,
                   Boolean registrationActive) {}

    record Match(String source, long id, Long resultId, Integer round, String stage, String court,
                 Long team1, List<Long> first, String firstFallback, Long team2, List<Long> second,
                 String secondFallback, Integer score1, Integer score2, String unit, String sets,
                 List<Long> winner, String status, String technical) {}
}
