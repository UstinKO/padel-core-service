package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.PublicClubQuery;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.application.tournament.PublicCatalogFilter;
import com.padle.core.web.discovery.PublicCatalogPage;
import com.padle.core.web.discovery.PublicHomeResponse;
import com.padle.core.contract.clubs.Club;
import com.padle.core.padelcoreservice.exception.PublicDiscoveryException;
import com.padle.core.padelcoreservice.mapper.PublicClubMapper;
import com.padle.core.padelcoreservice.mapper.PublicTournamentMapper;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.web.clubs.PublicClubCatalog;
import com.padle.core.web.discovery.PublicDiscovery;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicDiscoveryService implements PublicClubCatalog, PublicDiscovery {
    private final PublicTournamentCatalog catalog;
    private final PlayerProfiles players;
    private final PublicTournamentMapper tournamentMapper;
    private final PublicClubMapper clubMapper;
    private final PublicClubQuery clubQuery;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Override
    @Timed(name = "public.catalog.time", tags = {"service=public-discovery", "operation=catalog"})
    public PublicCatalogPage catalog(PublicCatalogFilter filter, int page, int size) {
        if (page < 0 || size < 1 || size > 50 || (long) page * size > Integer.MAX_VALUE
                || (filter.clubId() != null && filter.clubId() < 1)
                || (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to()))) {
            throw new PublicDiscoveryException("INVALID_CATALOG_FILTER");
        }
        var result = catalog.page(filter, page, size);
        return new PublicCatalogPage(result.events().stream()
                .map(value -> tournamentMapper.toPublicDto(value, baseUrl)).toList(),
                page, size, result.totalElements(), result.totalPages());
    }

    @Override
    @Timed(name = "public.home.time", tags = {"service=public-discovery", "operation=home"})
    public PublicHomeResponse home() {
        var result = catalog.upcoming(LocalDate.now(EventSchedule.zone(null)), 6);
        return new PublicHomeResponse(clubQuery.countActive(), players.countActive(),
                result.totalElements(), result.events().stream()
                .map(value -> tournamentMapper.toPublicDto(value, baseUrl)).toList());
    }

    @Override
    @Timed(name = "public.clubs.time", tags = {"service=public-discovery", "operation=clubs"})
    public List<Club> clubs() {
        return clubQuery.clubs().stream()
                .map(club -> clubMapper.toPublicDto(club, baseUrl)).toList();
    }

    @Override
    public Club club(Long id) {
        return clubQuery.club(id).map(club -> clubMapper.toPublicDto(club, baseUrl))
                .orElseThrow(() -> new PublicDiscoveryException("CLUB_NOT_FOUND"));
    }
}
