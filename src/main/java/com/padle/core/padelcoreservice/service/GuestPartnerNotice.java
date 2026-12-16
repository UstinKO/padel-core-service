package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.util.AfterCommit;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

final class GuestPartnerNotice {
    enum Kind { CONFIRMED, WAITLIST, CANCELLED, REMINDER }

    private GuestPartnerNotice() {}

    static void forward(EmailService email, Profile guest, Profile partner, Long bookedBy, Long mainPlayerId,
                        String eventName, Kind kind) {
        Optional.ofNullable(partner)
                .map(profile -> new Recipient(profile.id(), profile.activo(), profile.isGuestAccount(),
                        profile.email(), profile.locale()))
                .ifPresent(recipient -> forward(email, guest.getNombreCompleto(), recipient,
                        bookedBy, mainPlayerId, eventName, kind));
    }

    private static void forward(EmailService email, String guestName, Recipient recipient,
                                Long bookedBy, Long mainPlayerId, String eventName, Kind kind) {
        var bookerId = Optional.ofNullable(bookedBy).orElse(mainPlayerId);
        if (Objects.equals(bookerId, recipient.id()) && recipient.active() && !recipient.guest()
                && recipient.email() != null && !recipient.email().isBlank()) {
            AfterCommit.run(() -> email.sendGuestPartnerNotice(
                    recipient.email(), guestName, eventName, kind, recipient.locale()));
        }
    }

    private record Recipient(Long id, boolean active, boolean guest, String email, Locale locale) {}
}
