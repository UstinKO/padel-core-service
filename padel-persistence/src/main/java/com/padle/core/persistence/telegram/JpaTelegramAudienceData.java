package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaTelegramAudienceData implements TelegramAudienceData {
    private final PlayerRepository players;
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;

    @Override
    public List<Player> players() {
        return players.findAudiencePlayers().stream().map(JpaTelegramAudienceData::player).toList();
    }

    @Override
    public List<Registration> registrations(long tournamentId) {
        return registrations.findByTournamentId(tournamentId).stream().map(row -> new Registration(row.getId(),
                player(row.getPlayer()), Optional.ofNullable(row.getPartner()).map(JpaTelegramAudienceData::player),
                Boolean.TRUE.equals(row.getIsActive()), row.isCancelled(), row.isConfirmed(), row.isInWaitlist(),
                row.isPairableSolo(), row.needsReplacementInMain(), row.getStatus(), row.getTournament().getModalidad()))
                .toList();
    }

    @Override
    public Optional<String> tournamentName(long tournamentId) {
        return tournaments.findById(tournamentId).map(tournament -> tournament.getNombre());
    }

    private static Player player(PlayerPadel player) {
        return new Player(player.getId(), player.getNombreCompleto(), player.getNivelJugador(), player.getLocale(),
                player.isActivo(), player.isGuestAccount());
    }
}
