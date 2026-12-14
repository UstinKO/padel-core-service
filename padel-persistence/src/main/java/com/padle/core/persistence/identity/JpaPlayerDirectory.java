package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPlayerDirectory implements PlayerDirectory {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 2000;

    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;
    private final PlayerProfileMapper mapper;

    @Override
    public Page page(String number, String size, List<String> sort) {
        int pageNumber = parseBounded(number, 0, Integer.MAX_VALUE);
        int pageSize = parseBounded(size, DEFAULT_SIZE, MAX_SIZE);
        var page = players.findAll(PageRequest.of(pageNumber, pageSize == 0 ? DEFAULT_SIZE : pageSize,
                Sort.by(sort.stream().flatMap(value -> sortOrders(value).stream()).toList())));
        return new Page(page.getContent().stream().map(mapper::toProfile).toList(),
                page.getNumber(), page.getSize(), page.getPageable().getOffset(), page.getTotalElements(),
                page.getTotalPages(), page.getSort().isSorted());
    }

    @Override
    public List<Profile> newestFirst(Optional<Long> ownerId) {
        var scopedIds = ownerId.map(registrations::findPlayerIdsByTournamentOwnerId);
        return players.findAllByOrderByFechaRegistroDesc().stream()
                .filter(player -> scopedIds.isEmpty() || scopedIds.orElseThrow().contains(player.getId()))
                .map(mapper::toProfile).toList();
    }

    @Override
    public Set<Long> playerIdsWithRegistrations() {
        return Set.copyOf(registrations.findDistinctPlayerIds());
    }

    @Override
    public List<Profile> partnerCandidates(String query, long tournamentId, long excludeId,
                                           String phoneDigits, String telegramQuery) {
        return players.searchPartnerCandidates(query, tournamentId, excludeId, phoneDigits, telegramQuery)
                .stream().map(mapper::toProfile).toList();
    }

    @Override
    public List<Profile> rosterCandidates(String query, String phoneDigits, String telegramQuery) {
        return players.searchRosterCandidates(query, phoneDigits, telegramQuery)
                .stream().map(mapper::toProfile).toList();
    }

    @Override
    public List<Profile> activePlayers(String query, int limit) {
        return players.searchActivePlayers(query, PageRequest.of(0, limit))
                .stream().map(mapper::toProfile).toList();
    }

    private static int parseBounded(String value, int fallback, int max) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Math.min(max, Math.max(0, Integer.parseInt(value)));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static List<Sort.Order> sortOrders(String expression) {
        var parts = Arrays.stream(expression.split(","))
                .filter(part -> !part.replace(".", "").isBlank()).toList();
        if (parts.isEmpty()) return List.of();

        boolean ignoreCase = "ignorecase".equalsIgnoreCase(parts.get(parts.size() - 1));
        int size = parts.size() - (ignoreCase ? 1 : 0);
        if (size == 0) return List.of();

        var direction = Sort.Direction.fromOptionalString(parts.get(size - 1));
        return parts.subList(0, size - (direction.isPresent() ? 1 : 0)).stream()
                .map(property -> new Sort.Order(direction.orElse(Sort.Direction.ASC), property))
                .map(order -> ignoreCase ? order.ignoreCase() : order)
                .toList();
    }
}
