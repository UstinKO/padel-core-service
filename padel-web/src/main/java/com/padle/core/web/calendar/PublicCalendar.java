package com.padle.core.web.calendar;

public interface PublicCalendar {
    PublicCalendarFeed month(String month, PublicCalendarFilter filters);

    PublicCalendarFeed catalog(PublicCalendarFilter filters);
}
