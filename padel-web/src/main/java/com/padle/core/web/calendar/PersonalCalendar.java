package com.padle.core.web.calendar;

import org.springframework.security.core.Authentication;

public interface PersonalCalendar {
    PersonalCalendarResponse forCurrentPlayer(Authentication authentication, String month);
}
