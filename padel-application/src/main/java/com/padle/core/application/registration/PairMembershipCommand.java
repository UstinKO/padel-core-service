package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles.Profile;

import java.time.LocalDateTime;

/** Изменение состава выполняется под блокировкой турнира в транзакции вызывающего сценария. */
public class PairMembershipCommand {
    private final PairRegistrations pairs;

    public PairMembershipCommand(PairRegistrations pairs) {
        this.pairs = pairs;
    }

    public void retainAfterWithdrawal(long registrationId) {
        var remaining = pairs.find(registrationId).orElseThrow();
        remaining.setPartnerDetails(null);
        remaining.setMainPlayerId(remaining.getPlayer().id());
        remaining.setReplacementSearch(false);
        if (remaining.isInWaitlist()) {
            remaining.setIsDoubleRegistration(false);
            remaining.setWaitlistPosition(null);
        }
        pairs.save(remaining);
    }

    public PairRegistration replaceMember(PairRegistration old, PairRegistration remaining, Profile newcomer) {
        var teammate = remaining.getPlayer();
        var replacement = PairRegistration.builder()
                .tournament(old.getTournament())
                .player(newcomer)
                .registrationDate(LocalDateTime.now())
                .queuedAt(remaining.queueTime())
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(teammate.id())
                .pairBookingId(old.getPairBookingId())
                .pairBookedBy(old.getPairBookedBy())
                .status(old.getStatus())
                .position(old.getPosition())
                .waitlistPosition(old.getWaitlistPosition())
                .terms(old.getTerms())
                .build();
        replacement.setPartnerDetails(teammate);
        remaining.setPartnerDetails(newcomer);
        remaining.setMainPlayerId(teammate.id());
        pairs.save(remaining);
        return pairs.saveOrReactivate(replacement);
    }
}
