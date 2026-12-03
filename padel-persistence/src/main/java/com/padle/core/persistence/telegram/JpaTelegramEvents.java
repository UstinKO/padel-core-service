package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.TelegramEvents;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class JpaTelegramEvents implements TelegramEvents {
    private final TournamentRepository tournaments;

    @Override
    @Transactional(readOnly = true)
    public List<Event> activeOn(Collection<LocalDate> dates) {
        return tournaments.findByFechaInicioInAndActive(dates).stream()
                .map(t -> new Event(t.getId(), t.getFechaHoraInicioCompleta(), t.getTimeZone(),
                        Boolean.TRUE.equals(t.getIsActive()), Boolean.TRUE.equals(t.getTestTournament()), t.getEstado()))
                .toList();
    }
}
