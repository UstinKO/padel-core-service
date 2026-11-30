package com.padle.core.persistence.tournament;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentListDetails;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JpaTournamentListDetails implements TournamentListDetails {
    private final TournamentRegistrationRepository registrations;
    private final InternalClubReadPort clubReads;

    @Override
    public Map<Long, Details> load(List<Key> tournaments) {
        if (tournaments.isEmpty()) return Map.of();
        var clubs = clubReads.findByIds(tournaments.stream().map(Key::clubId).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        var singles = tournaments.stream().filter(key -> key.modalidad() != Modalidad.DOBLES).map(Key::id).toList();
        var doubles = tournaments.stream().filter(key -> key.modalidad() == Modalidad.DOBLES).map(Key::id).toList();
        var occupied = new HashMap<Long, Integer>();
        var waiting = new HashMap<Long, Integer>();
        if (!singles.isEmpty()) {
            for (var row : registrations.countStatusesByTournamentIds(singles,
                    List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLIST))) {
                var counts = row.getStatus() == RegistrationStatus.CONFIRMED ? occupied : waiting;
                counts.put(row.getTournamentId(), (int) row.getTotal());
            }
        }
        if (!doubles.isEmpty()) {
            collectPairs(registrations.countConfirmedPairsByTournamentIds(doubles), occupied);
            collectPairs(registrations.countWaitlistPairsByTournamentIds(doubles), waiting);
        }
        var result = new HashMap<Long, Details>();
        for (Key event : tournaments) {
            var club = event.clubId() == null ? null : clubs.get(event.clubId());
            result.put(event.id(), new Details(club == null ? null : club.name(),
                    club == null ? null : club.formattedAddress(),
                    occupied.getOrDefault(event.id(), 0), waiting.getOrDefault(event.id(), 0)));
        }
        return result;
    }

    private static void collectPairs(List<TournamentRegistrationRepository.TournamentCount> rows, Map<Long, Integer> counts) {
        for (var row : rows) {
            counts.put(row.getTournamentId(), (int) row.getTotal());
        }
    }
}
