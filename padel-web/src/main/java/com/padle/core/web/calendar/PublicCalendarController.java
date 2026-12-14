package com.padle.core.web.calendar;

import com.padle.core.application.tournament.EventFormat;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/calendar")
public class PublicCalendarController {
    private final PublicCalendar calendar;

    public PublicCalendarController(PublicCalendar calendar) {
        this.calendar = calendar;
    }

    @ModelAttribute("filters")
    public PublicCalendarFilter filters(@RequestParam(required = false) Long clubId,
            @RequestParam(required = false) Long organizerId, @RequestParam(required = false) EventFormat format,
            @RequestParam(required = false) GenderFormat gender, @RequestParam(required = false) Nivel level) {
        return new PublicCalendarFilter(clubId, organizerId, format, gender, level);
    }

    @GetMapping
    public ResponseEntity<PublicCalendarFeed> month(@RequestParam(required = false) String month,
            @ModelAttribute("filters") PublicCalendarFilter filters) {
        return response(calendar.month(month, filters));
    }

    @GetMapping("/catalog")
    public ResponseEntity<PublicCalendarFeed> catalog(@ModelAttribute("filters") PublicCalendarFilter filters) {
        return response(calendar.catalog(filters));
    }

    private static ResponseEntity<PublicCalendarFeed> response(PublicCalendarFeed body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
