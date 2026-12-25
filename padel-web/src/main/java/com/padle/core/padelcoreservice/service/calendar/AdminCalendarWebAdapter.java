package com.padle.core.padelcoreservice.service.calendar;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.calendar.AdminCalendarMonth;
import com.padle.core.web.calendar.AdminCalendarRead;
import java.time.YearMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class AdminCalendarWebAdapter implements AdminCalendarRead {
    private final AdminCalendarService calendar;

    @Override
    public AdminCalendarMonth month(Authentication authentication, YearMonth month, Filters filters) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("OWNER_REQUIRED");
        }
        return calendar.month(owner, month, filters);
    }
}
