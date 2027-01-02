package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaTelegramParticipationData implements TelegramParticipationData {
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final PlayerRepository players;

    @Override
    @Transactional(readOnly = true)
    public Optional<Event> event(long id) { return tournaments.findById(id).map(JpaTelegramParticipationData::event); }

    @Override
    @Transactional
    public Optional<Event> lockEvent(long id) { return tournaments.lockById(id).map(JpaTelegramParticipationData::event); }

    @Override
    @Transactional(readOnly = true)
    public Optional<Player> player(long id) { return players.findById(id).map(JpaTelegramParticipationData::player); }

    @Override
    @Transactional(readOnly = true)
    public Optional<Registration> registration(long id) {
        return registrations.findById(id).map(JpaTelegramParticipationData::registration);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Registration> registrations(long tournamentId) {
        return registrations.findByTournamentId(tournamentId).stream().map(JpaTelegramParticipationData::registration).toList();
    }

    private static Registration registration(TournamentRegistration row) {
        return new Registration(row.getId(), row.getCancellationVersion(), player(row.getPlayer()), row.getPairBookedBy(),
                Boolean.TRUE.equals(row.getIsActive()), row.isConfirmed(), event(row.getTournament()));
    }

    private static Player player(PlayerPadel player) {
        return new Player(player.getId(), player.getNombreCompleto(), player.getLocale(), player.isActivo(), player.isGuestAccount());
    }

    private static Event event(Tournament tournament) {
        return new Event(tournament.getId(), tournament.getNombre(), tournament.getClubId(),
                tournament.getFechaHoraInicioCompleta(), tournament.getTimeZone(), Boolean.TRUE.equals(tournament.getIsActive()),
                Boolean.TRUE.equals(tournament.getTestTournament()), tournament.getEstado(),
                tournament.getTipo() == TournamentType.PADEL_CLINIC && tournament.getModalidad() == Modalidad.INDIVIDUAL,
                tournament.getModalidad() == Modalidad.DOBLES);
    }
}
