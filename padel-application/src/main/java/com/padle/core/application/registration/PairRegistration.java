package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.TournamentCard;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Состав и состояние заявки в операции над парой. Запись выполняется явно через порт. */
@Getter
@Setter
@Builder
public class PairRegistration {
    private final Long id;
    private final TournamentCard tournament;
    private final Profile player;
    private Profile partner;
    @Builder.Default private Boolean isActive = true;
    @Builder.Default private Boolean isDoubleRegistration = false;
    private Long mainPlayerId;
    private UUID pairBookingId;
    private Long pairBookedBy;
    private LocalDateTime registrationDate;
    private LocalDateTime queuedAt;
    private final LocalDateTime updatedAt;
    private final Boolean attended;
    private final Boolean partnerAttended;
    private final Boolean participationConfirmed;
    private final LocalDateTime attendedAt;
    private final LocalDateTime partnerAttendedAt;
    private RegistrationStatus status;
    private Integer position;
    private Integer waitlistPosition;
    private Boolean notifiedAboutVacancy;
    private LocalDateTime invitationExpiresAt;
    private String waitlistConfirmationToken;
    @Builder.Default private Long cancellationVersion = 0L;
    private LocalDateTime cancellationDate;
    private String cancellationReason;
    private String partnerFirstName;
    private String partnerLastName;
    private String partnerPhone;
    private String partnerEmail;
    private String partnerTelegram;
    private String partnerRegistrationToken;
    private LocalDateTime partnerTokenExpiry;
    private Long pairProposerRegId;
    private String partnerActionToken;
    @Builder.Default private Boolean shareContacts = false;
    private boolean replacementSearch;
    private Terms terms;

    public LocalDateTime queueTime() {
        return queuedAt == null ? registrationDate : queuedAt;
    }

    public void setPartnerDetails(Profile profile) {
        partner = profile;
        partnerFirstName = profile == null ? null : profile.nombre();
        partnerLastName = profile == null ? null : profile.apellido();
        partnerPhone = profile == null ? null : profile.telefono();
        partnerEmail = profile == null ? null : profile.email();
        partnerTelegram = profile == null ? null : profile.telegramUsername();
    }

    public boolean isConfirmed() {
        return status == RegistrationStatus.CONFIRMED;
    }

    public boolean isInWaitlist() {
        return status == RegistrationStatus.WAITLIST;
    }

    public boolean isCancelled() {
        return status == RegistrationStatus.CANCELLED;
    }

    public boolean isPairableSolo() {
        return Boolean.TRUE.equals(isActive) && !Boolean.TRUE.equals(isDoubleRegistration) && partner == null
                && (status == RegistrationStatus.SOLO_SEARCH || status == RegistrationStatus.SOLO_ADD_LATER
                    || isInWaitlist());
    }

    public boolean needsReplacementInMain() {
        return isConfirmed() && Boolean.TRUE.equals(isActive) && Boolean.TRUE.equals(isDoubleRegistration)
                && partner == null && mainPlayerId != null;
    }

    public boolean canFormPairThroughSearch() {
        return isPairableSolo() || (needsReplacementInMain() && replacementSearch);
    }

    public boolean isRosterSingle() {
        return isRosterSingle(isPairableSolo(), needsReplacementInMain(), partnerFirstName);
    }

    public static boolean isRosterSingle(boolean pairable, boolean replacement, String partnerFirstName) {
        return pairable || (replacement && (partnerFirstName == null || partnerFirstName.isBlank()));
    }

    public Optional<LocalDateTime> pairReadyAt(PairRegistration partnerRow) {
        return readyAtWith(partnerRow.getAttendedAt());
    }

    public Optional<LocalDateTime> pairReadyAtWithGuest() {
        return readyAtWith(partnerAttendedAt);
    }

    private Optional<LocalDateTime> readyAtWith(LocalDateTime partnerTime) {
        return Optional.ofNullable(attendedAt).flatMap(first -> Optional.ofNullable(partnerTime)
                .map(second -> first.isAfter(second) ? first : second));
    }

    public boolean isActivePartnerOf(PairRegistration registration) {
        return !getId().equals(registration.getId())
                && Boolean.TRUE.equals(getIsActive()) && Boolean.TRUE.equals(getIsDoubleRegistration())
                && (registration.getPairBookingId() != null
                        ? registration.getPairBookingId().equals(getPairBookingId())
                        : (registration.getMainPlayerId() != null
                            && Objects.equals(getMainPlayerId(), registration.getMainPlayerId()))
                            || Optional.ofNullable(getPartner())
                                    .map(partner -> partner.id().equals(registration.getPlayer().id()))
                                    .orElse(false));
    }

    public boolean hasAcceptedPairTerms() {
        return pairBookingId != null && pairBookedBy != null && terms != null && terms.acceptedAt() != null
                && terms.version() != null && terms.version() > 0 && Objects.equals(pairBookedBy, terms.acceptedBy());
    }

    public void confirm() {
        status = RegistrationStatus.CONFIRMED;
        waitlistPosition = null;
        invitationExpiresAt = null;
        notifiedAboutVacancy = null;
        waitlistConfirmationToken = null;
    }

    public void moveToWaitlist(int waitlistPosition) {
        status = RegistrationStatus.WAITLIST;
        this.waitlistPosition = waitlistPosition;
        position = null;
        invitationExpiresAt = null;
        notifiedAboutVacancy = false;
        waitlistConfirmationToken = null;
    }

    public TournamentRegistrations.View view() {
        return new TournamentRegistrations.View(id, tournament.id(), tournament.fields().nombre(),
                tournament.fields().mostrarNivel(), player, partner, isActive, status, registrationDate, position,
                waitlistPosition, cancellationVersion, cancellationDate, cancellationReason, notifiedAboutVacancy,
                isDoubleRegistration, mainPlayerId, pairBookingId, pairBookedBy, partnerFirstName, partnerLastName,
                partnerPhone, partnerEmail, partnerTelegram, partnerRegistrationToken, partnerTokenExpiry, shareContacts,
                isPairableSolo(), needsReplacementInMain());
    }

    public RegistrationPairPositions.Entry pairPosition() {
        return new RegistrationPairPositions.Entry(player.id(), mainPlayerId, status);
    }

    public record Terms(Integer version, LocalDateTime acceptedAt, Long acceptedBy, BigDecimal pricePerPlayer,
                        String currency, LocalDateTime freeUntil, BigDecimal lateFraction) {}
}
