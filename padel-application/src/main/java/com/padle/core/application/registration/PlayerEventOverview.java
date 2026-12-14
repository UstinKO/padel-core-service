package com.padle.core.application.registration;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record PlayerEventOverview(List<Entry> upcoming, List<Entry> history) {

    public enum Action { WITHDRAW, CANCEL_PAIR, CHANGE_CONTACT_VISIBILITY, SEARCH_REPLACEMENT }
    public enum Mode { INDIVIDUAL, SOLO, PAIR }
    public enum ParticipationAction { CONFIRM, DECLINE }

    public record Event(Long id, String name, TournamentType type, TournamentStatus status,
                        Modalidad modality, GenderFormat gender, Nivel level, OffsetDateTime startsAt,
                        String clubName) {}
    public record Entry(Event event, Long registrationId, Long version, RegistrationStatus registrationStatus,
                        Mode mode, String partnerName, LocalDateTime queuedAt, Integer queuePosition,
                        ParticipationStatus participationStatus, List<Participation> participation,
                        boolean replacementNeeded, boolean replacementSearch, boolean shareContacts,
                        PaymentStatus paymentStatus, List<Action> availableActions,
                        List<CancellationHistory.Entry> cancellations, boolean cancellationDeadlinePassed) {}
    public record Participation(UUID requestId, String playerName, ParticipationStatus status,
                                boolean delegated, List<ParticipationAction> availableActions) {}
}
