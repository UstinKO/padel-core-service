package com.padle.core.web.calendar;

import java.util.Locale;

public interface TournamentCalendar {
    CalendarEvent getEvent(Long id, Locale locale);
}
