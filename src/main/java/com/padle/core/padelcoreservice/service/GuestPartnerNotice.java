package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.util.AfterCommit;

import java.util.Objects;
import java.util.Optional;

final class GuestPartnerNotice {
    enum Kind { CONFIRMED, WAITLIST, CANCELLED, REMINDER }

    private GuestPartnerNotice() {}

    static void forward(EmailService email, Profile guest, Profile partner, Long bookedBy, Long mainPlayerId,
                        String eventName, Kind kind) {
        var bookerId = Optional.ofNullable(bookedBy).orElse(mainPlayerId);
        Optional.ofNullable(partner)
                .filter(booker -> Objects.equals(bookerId, booker.id()))
                .filter(Profile::activo)
                .filter(booker -> !booker.isGuestAccount() && booker.email() != null && !booker.email().isBlank())
                .ifPresent(booker -> AfterCommit.run(() -> email.sendGuestPartnerNotice(
                        booker.email(), guest.getNombreCompleto(), eventName, kind, booker.locale())));
    }

    static void forward(EmailService email, TournamentRegistration registration, String eventName, Kind kind) {
        var guest = registration.getPlayer();
        var bookerId = Optional.ofNullable(registration.getPairBookedBy()).orElse(registration.getMainPlayerId());
        Optional.ofNullable(registration.getPartner())
                .filter(partner -> Objects.equals(bookerId, partner.getId()))
                .filter(PlayerPadel::isActivo)
                .filter(partner -> !partner.isGuestAccount() && partner.getEmail() != null && !partner.getEmail().isBlank())
                .ifPresent(booker -> {
                    String recipient = booker.getEmail();
                    String partnerName = guest.getNombreCompleto();
                    var locale = booker.getLocale();
                    AfterCommit.run(() -> email.sendGuestPartnerNotice(recipient, partnerName, eventName, kind, locale));
                });
    }
}
