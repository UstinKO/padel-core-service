package com.padle.core.application.registration;

import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;

import java.time.LocalDateTime;

public final class PlayerCancellationPolicy {
    private PlayerCancellationPolicy() {}

    public static boolean versionChanged(Boolean active, Long currentVersion, Long expectedVersion) {
        return Boolean.TRUE.equals(active)
                && expectedVersion != null && !expectedVersion.equals(currentVersion);
    }

    public static boolean beforeDeadline(TournamentCard event, LocalDateTime now) {
        var fields = event.fields();
        return now.isBefore(TournamentCard.effectiveCancellationDeadline(
                fields.fechaInicio(), fields.horaInicio(), fields.deadlineCancelacion()));
    }

    public static RosterUpdate afterWithdrawal(Modalidad mode, RegistrationStatus previousStatus,
                                              boolean hasRemainingPartner) {
        boolean heldPlace = heldPlace(previousStatus);
        if (mode == Modalidad.DOBLES) {
            return (heldPlace && !hasRemainingPartner) || previousStatus == RegistrationStatus.WAITLIST
                    ? RosterUpdate.PAIR_QUEUE : RosterUpdate.NONE;
        }
        return heldPlace ? RosterUpdate.INDIVIDUAL_QUEUE : RosterUpdate.NONE;
    }

    public static boolean heldPlace(RegistrationStatus status) {
        return status == RegistrationStatus.CONFIRMED || status == RegistrationStatus.PAIR_REGISTERED;
    }

    public enum RosterUpdate { NONE, PAIR_QUEUE, INDIVIDUAL_QUEUE }
}
