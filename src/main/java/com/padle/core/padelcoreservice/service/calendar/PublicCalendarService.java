package com.padle.core.padelcoreservice.service.calendar;

import com.padle.core.application.tournament.DeclaredEventLevel;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.web.calendar.OrganizerOrganization;
import com.padle.core.web.calendar.PublicCalendar;
import com.padle.core.web.calendar.PublicCalendarFeed;
import com.padle.core.web.calendar.PublicCalendarFeed.Facets;
import com.padle.core.padelcoreservice.dto.calendar.PersonalCalendarResponse;
import com.padle.core.web.calendar.PublicCalendarFeed.Venue;
import com.padle.core.web.calendar.PublicCalendarFilter;
import com.padle.core.padelcoreservice.exception.PublicDiscoveryException;
import com.padle.core.padelcoreservice.mapper.PublicCalendarMapper;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.EventFormat;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.service.OrganizerOrganizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicCalendarService implements PublicCalendar {
    private final PublicTournamentCatalog catalog;
    private final OrganizerOrganizationService organizations;
    private final PublicCalendarMapper mapper;

    @Override
    @Timed(name = "public.calendar.month", tags = {"type=calendar"})
    public PublicCalendarFeed month(String month, PublicCalendarFilter filters) {
        var range = PublicCalendarRange.of(month);
        return feed(range.month().toString(), range.from(), range.to(), filters);
    }

    @Override
    @Timed(name = "public.calendar.catalog", tags = {"type=calendar"})
    public PublicCalendarFeed catalog(PublicCalendarFilter filters) {
        return feed("", null, null, filters);
    }

    @Timed(name = "public.calendar.personal", tags = {"type=calendar"})
    public PersonalCalendarResponse personal(long playerId, String month) {
        var own = Optional.ofNullable(month).map(PublicCalendarRange::of)
                .map(range -> catalog.participation(playerId, range.from(), range.to()))
                .orElseGet(() -> catalog.participation(playerId, null, null));
        return new PersonalCalendarResponse(playerId, own.stream().map(mapper::participation).toList());
    }

    private PublicCalendarFeed feed(String month, LocalDate from, LocalDate to, PublicCalendarFilter filters) {
        validate(filters);
        List<Event> visible = catalog.calendar(from, to);
        List<OrganizerOrganization> names = organizations.forOwners(visible.stream().map(Event::ownerId).toList());
        Map<Long, OrganizerOrganization> byId = names.stream()
                .collect(Collectors.toMap(OrganizerOrganization::id, Function.identity()));
        Instant now = Instant.now();
        var events = visible.stream().filter(event -> matches(event, filters))
                .map(event -> mapper.event(event, byId, now)).toList();
        return new PublicCalendarFeed(month, LocalDate.now(EventSchedule.zone(null)), from, to,
                events, facets(visible, names));
    }

    private static boolean matches(Event event, PublicCalendarFilter filters) {
        return (filters.clubId() == null || filters.clubId().equals(event.clubId()))
                && (filters.organizerId() == null || filters.organizerId().equals(event.ownerId()))
                && (filters.format() == null || filters.format() == EventFormat.of(event.tipo(), event.modalidad()))
                && (filters.gender() == null || filters.gender() == event.generoFormato())
                && (filters.level() == null || DeclaredEventLevel.matches(event.categoriaNivel(), filters.level()));
    }

    private static Facets facets(List<Event> visible, List<OrganizerOrganization> names) {
        var venues = visible.stream().filter(event -> event.clubId() != null)
                .map(event -> new Venue(event.clubId(), event.details().clubNombre())).distinct()
                .sorted(Comparator.comparing(Venue::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(Venue::id)).toList();
        return new Facets(venues, names, List.of(EventFormat.values()), List.of(GenderFormat.values()),
                Arrays.stream(Nivel.values()).filter(level -> level != Nivel.SIN_ESPECIFICAR).toList());
    }

    private static void validate(PublicCalendarFilter filters) {
        if (filters.clubId() != null && filters.clubId() < 1
                || filters.organizerId() != null && filters.organizerId() < 1) {
            throw new PublicDiscoveryException("INVALID_CATALOG_FILTER");
        }
    }
}
