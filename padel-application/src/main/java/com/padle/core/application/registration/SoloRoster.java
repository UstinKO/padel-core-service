package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import com.padle.core.application.registration.SoloRosterOperations.History;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class SoloRoster {
    private SoloRoster() {}
    public enum Kind { SEARCH, ADD_LATER }
    public record PlayerInput(Long id, String firstName, String lastName, String phone, String telegram,
                              PlayingSide playingSide) {
        public PlayerInput(Long id, String firstName, String lastName, String phone, String telegram) {
            this(id, firstName, lastName, phone, telegram, null);
        }
    }
    public record Command(UUID requestId, Action action, Long registrationId,
                          Long partnerRegistrationId, PlayerInput player, Kind kind,
                          boolean overrideLevel, String expectedState) {}
    public record Money(Long id, BigDecimal amount, String currency, String status, String method,
                        String transactionId, String notes) {}
    public record Participant(Long registrationId, Long playerId, String name, String level, String status,
                              boolean reserve, boolean attended, List<Money> payments, PlayingSide playingSide) {}
    public record Preview(String state, List<Participant> participants, String resultingStatus,
                          boolean levelOverrideRequired, Long existingRegistrationId, String existingPair,
                          Impact impact) {}
    public record Impact(Integer position, LocalDateTime queuedAt, boolean releasesPlace,
                         boolean usesSingle, boolean afterStart, PairBookingTerms.Cancellation settlement,
                         SplitTerms splitTerms) {}
    /** Условия исходного места после разъединения. Расчёт отмены при этом не создаётся. */
    public record SplitTerms(OffsetDateTime freeUntil, String currency, BigDecimal lateObligation,
                             BigDecimal keptPaid, BigDecimal reservePaid) {}
    public record Pair(Long firstId, Long secondId, String firstName, String secondName, boolean started) {}
    public record Departure(Long playerId, String name, String partner, LocalDateTime at, String actor,
                            Long actorId, String reason, List<Money> payments) {}
    public record Result(UUID requestId, Long registrationId, Long partnerRegistrationId,
                         String status, boolean existing) {}
    public record Board(List<Participant> singles, List<Participant> cancelled, List<History> history,
                        List<Pair> pairs, List<Departure> departures) {}
    public record Found(Long playerId, String name, String level, Long registrationId,
                        boolean single, String pair, String status, PlayingSide playingSide) {}
}
