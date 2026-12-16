package com.padle.core.web.calendar;

import com.padle.core.application.tournament.EventFormat;
import com.padle.core.application.tournament.EventTiming;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.web.calendar.AdminCalendarRead.Filters;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.time.YearMonth;
import java.util.Optional;

@RestController
@RequestMapping("/api/admin/events/calendar")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OWNER', 'ORGANIZER', 'CLUB_ADMIN')")
public class AdminCalendarController {
    private final AdminCalendarRead calendar;

    @GetMapping
    public ResponseEntity<AdminCalendarMonth> month(Authentication authentication,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) Long clubId,
            @RequestParam(required = false) EventFormat format,
            @RequestParam(required = false) GenderFormat gender,
            @RequestParam(required = false) Nivel level,
            @RequestParam(required = false) TournamentStatus status,
            @RequestParam(required = false) Long organizerId) {
        YearMonth selected = Optional.ofNullable(month).map(YearMonth::parse)
                .orElseGet(() -> YearMonth.now(EventTiming.zone(EventTiming.DEFAULT_ZONE)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(calendar.month(authentication, selected,
                new Filters(clubId, format, gender, level, status, organizerId)));
    }
}
