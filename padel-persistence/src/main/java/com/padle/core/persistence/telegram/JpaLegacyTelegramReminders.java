package com.padle.core.persistence.telegram;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaLegacyTelegramReminders implements LegacyTelegramReminders {
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;

    @Override
    public List<Event> activeOn(Collection<LocalDate> dates) {
        return tournaments.findByFechaInicioInAndActive(dates).stream().map(JpaLegacyTelegramReminders::event).toList();
    }

    @Override
    public Optional<Event> event(long id) {
        return tournaments.findById(id).map(JpaLegacyTelegramReminders::event);
    }

    @Override
    public List<Recipient> recipients(long eventId) {
        return registrations.findByTournamentIdAndStatus(eventId, RegistrationStatus.CONFIRMED).stream()
                .map(row -> new Recipient(row.getPlayer().getId(), row.getPlayer().getTelegramUsername(),
                        row.getPlayer().getTelegramChatId())).toList();
    }

    private static Event event(Tournament tournament) {
        return new Event(tournament.getId(), tournament.getClubId(), tournament.getNombre(),
                tournament.getFechaInicio(), tournament.getHoraInicio());
    }
}
