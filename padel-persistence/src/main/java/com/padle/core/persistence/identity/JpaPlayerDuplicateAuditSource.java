package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerDuplicateAuditSource;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPlayerDuplicateAuditSource implements PlayerDuplicateAuditSource {
    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;
    private final PlayerProfileMapper mapper;

    @Override
    public Snapshot snapshot() {
        var profiles = players.findAll().stream().map(mapper::toProfile).toList();
        return new Snapshot(profiles, Set.copyOf(registrations.findPartnerInviteCreatedPlayerIds()));
    }
}
