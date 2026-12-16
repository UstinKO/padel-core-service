package com.padle.core.web.calendar;

import com.padle.core.application.tournament.EventFormat;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import java.time.YearMonth;
import org.springframework.security.core.Authentication;

public interface AdminCalendarRead {
    AdminCalendarMonth month(Authentication authentication, YearMonth month, Filters filters);

    record Filters(Long clubId, EventFormat format, GenderFormat gender, Nivel level,
                   TournamentStatus status, Long organizerId) {}
}
