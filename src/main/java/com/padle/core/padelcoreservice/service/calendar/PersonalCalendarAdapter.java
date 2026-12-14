package com.padle.core.padelcoreservice.service.calendar;

import com.padle.core.padelcoreservice.service.AccountService;
import com.padle.core.web.calendar.PersonalCalendar;
import com.padle.core.web.calendar.PersonalCalendarResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PersonalCalendarAdapter implements PersonalCalendar {
    private final AccountService accounts;
    private final PublicCalendarService calendar;

    @Override
    public PersonalCalendarResponse forCurrentPlayer(Authentication authentication, String month) {
        return calendar.personal(accounts.player(authentication).id(), month);
    }
}
