package com.padle.core.web.calendar;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasRole('PLAYER')")
public class PersonalCalendarController {
    private final PersonalCalendar calendar;

    public PersonalCalendarController(PersonalCalendar calendar) {
        this.calendar = calendar;
    }

    @GetMapping("/api/players/me/calendar")
    public ResponseEntity<PersonalCalendarResponse> personal(Authentication authentication,
            @RequestParam(required = false) String month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, "Cookie, Authorization")
                .body(calendar.forCurrentPlayer(authentication, month));
    }
}
