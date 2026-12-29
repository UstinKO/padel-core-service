package com.padle.core.padelcoreservice.league;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.padelcoreservice.controller.league.LeagueService;
import com.padle.core.padelcoreservice.league.LeagueTelegramIdentity.VerifiedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class LeagueTelegramMembership {
    public enum Status { DISABLED, CONNECT_ACCOUNT, LINKED, NEEDS_HELP }

    private final LeagueService league;
    private final PlayerTelegramConnections connections;
    private final PlayerProfiles profiles;

    public LeagueTelegramMembership(LeagueService league, PlayerTelegramConnections connections, PlayerProfiles profiles) {
        this.league = league;
        this.connections = connections;
        this.profiles = profiles;
    }

    @Transactional
    public Status connect(VerifiedUser user) {
        if (!league.playerSelfServiceEnabled()) return Status.DISABLED;
        connections.guardConnections();
        return playerId(user.id())
                .map(account -> league.linkTelegramParticipant(account, user.username()) ? Status.LINKED : Status.NEEDS_HELP)
                .orElse(Status.CONNECT_ACCOUNT);
    }

    public Optional<Long> playerId(long telegramId) {
        return connections.byUser(telegramId)
                .flatMap(connection -> profiles.findById(connection.playerId()))
                .filter(player -> player.activo() && player.emailConfirmado() && !player.isGuestAccount())
                .map(PlayerProfiles.Profile::id);
    }
}
