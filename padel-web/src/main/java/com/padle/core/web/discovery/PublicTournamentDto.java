package com.padle.core.web.discovery;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Публичный контракт расписания для мобильного приложения. Без полей управления
 * ({@code ownerId}, {@code createdBy}) и контакта организатора. Только ответ деталей
 * дополняется публичными именами участников; см. {@code docs/endpoints/public-schedule.md}.
 */
public record PublicTournamentDto(
        Long id,
        String name,
        Club club,
        TournamentType type,
        Modalidad modality,
        GenderFormat gender,
        String level,
        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime startsAt,
        String timeZone,
        String duration,
        BigDecimal price,
        String currency,
        TournamentStatus status,
        boolean registrationOpen,
        int capacity,
        CapacityUnit capacityUnit,
        int occupied,
        int available,
        int waitlistCount,
        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime cancellationDeadline,
        String description,
        String websiteUrl,
        @JsonInclude(JsonInclude.Include.NON_NULL) Participants participants,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean participantsVisible
) {
    public static PublicTournamentDto withParticipants(PublicTournamentDto base, Participants roster, boolean visible) {
        return new PublicTournamentDto(base.id, base.name, base.club, base.type, base.modality,
                base.gender, base.level, base.startsAt, base.timeZone, base.duration, base.price,
                base.currency, base.status, base.registrationOpen, base.capacity, base.capacityUnit,
                base.occupied, base.available, base.waitlistCount, base.cancellationDeadline,
                base.description, base.websiteUrl, roster, visible);
    }

    public record Participant(String id, List<String> names, boolean seekingPartner) {}
    public record Participants(List<Participant> confirmed, List<Participant> waitlist) {}
    public record Club(Long id, String name, String address) {}

    public enum CapacityUnit { PLAYERS, PAIRS }
}
