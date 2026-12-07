package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.service.GuestPartnerNotice.Recipient;
import com.padle.core.persistence.tournament.TournamentRegistration;

import java.util.Optional;

final class LegacyGuestPartnerNotice {
    private LegacyGuestPartnerNotice() {}

    static void forward(EmailService email, TournamentRegistration row, String eventName, GuestPartnerNotice.Kind kind) {
        Optional.ofNullable(row.getPartner())
                .map(partner -> new Recipient(partner.getId(), partner.isActivo(), partner.isGuestAccount(),
                        partner.getEmail(), partner.getLocale()))
                .ifPresent(recipient -> GuestPartnerNotice.forward(email, row.getPlayer().getNombreCompleto(),
                        recipient, row.getPairBookedBy(), row.getMainPlayerId(), eventName, kind));
    }
}
