package com.padle.core.web.calendar;

import com.padle.core.application.tournament.EventFormat;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;

public record PublicCalendarFilter(Long clubId, Long organizerId, EventFormat format, GenderFormat gender, Nivel level) {}
