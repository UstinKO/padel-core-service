package com.padle.core.padelcoreservice.service.cancellation;

import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.CancellationHistory.Entry;
import com.padle.core.application.registration.CancellationHistory.Result;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.CancellationHistoryMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.registration.RegistrationCancellationHistory.Event;
import com.padle.core.application.registration.RegistrationCancellationHistory.Member;
import com.padle.core.application.registration.RegistrationCancellationHistory.ReceiptKey;
import com.padle.core.padelcoreservice.service.PairTermsService.Cancellation;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RegistrationCancellationService {
    private final CanchaBookingLifecycle bookingPrices;
    private final RegistrationCancellationHistory history;
    private final TournamentRegistrations registrations;
    private final CancellationHistoryMapper mapper;
    private final TournamentAccessService access;
    private final ObjectMapper json;
    private final MessageSource messages;

    @Transactional(propagation = Propagation.MANDATORY)
    public Result cancel(List<Candidate> source, CancellationContext context, String reason) {
        var rows = source.stream().filter(row -> Boolean.TRUE.equals(row.active())).toList();
        if (rows.isEmpty()) {
            return new Result(false, null, null);
        }
        long tournamentId = rows.get(0).tournamentId();
        if (rows.stream().anyMatch(row -> row.tournamentId() != tournamentId)) {
            throw new IllegalArgumentException("Отмена должна относиться к одному турниру");
        }
        var id = UUID.randomUUID();
        var at = LocalDateTime.now();
        insertEvent(id, tournamentId, at, context);
        rows.forEach(row -> {
            long version = row.version() + 1;
            history.member(id, new Member(row.id(), version, row.playerId(), row.status(),
                    row.registrationDate(), row.pairBookingId(), row.partnerId()));
            bookingPrices.cancelled(row.id(), row.version(), id);
            registrations.cancel(row.id(), version, at, reason);
        });
        return new Result(true, id, at);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean cancelIndividual(View row, CancellationContext context, String reason) {
        return cancel(List.of(Candidate.from(row)), context, reason).changed();
    }

    private void insertEvent(UUID id, long tournamentId, LocalDateTime at, CancellationContext context) {
        history.insert(new Event(id, tournamentId, at, context.initiator(), context.actorId(),
                context.scope(), context.reason(), context.channel(), context.organizerComment()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveReceipt(UUID event, long registrationId, long version, long actor, String token, Cancellation quote) {
        var key = new ReceiptKey(registrationId, version, actor, digest(token));
        history.saveReceipt(event, key, json.writeValueAsString(mapper.receipt(quote, "")));
    }

    public Optional<Cancellation> replay(Candidate row, long actor, String token) {
        if (Boolean.TRUE.equals(row.active())) {
            return Optional.empty();
        }
        return history.receipt(new ReceiptKey(row.id(), row.version(), actor, digest(token)))
                .map(body -> mapper.receipt(json.readValue(body, Cancellation.class), token));
    }

    @Timed(name = "registration.cancellation.history.time", tags = {"operation=player"})
    public List<Entry> forPlayer(Long playerId, Collection<Long> eventIds) {
        if (playerId == null) {
            throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        }
        return history.forPlayer(playerId, eventIds);
    }

    @Timed(name = "registration.cancellation.history.time", tags = {"operation=manager"})
    public List<Entry> forManager(Owner owner, long tournamentId) {
        if (owner == null) throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        access.assertCanManageTournament(owner, tournamentId);
        return history.forManager(tournamentId);
    }

    public CancellationContext organizer(Owner owner, Scope scope, String comment) {
        try {
            return CancellationContext.organizer(owner, scope, comment);
        } catch (IllegalArgumentException exception) {
            throw new TournamentRegistrationException(messages.getMessage(
                    "registration.cancellation.comment.invalid", null, LocaleContextHolder.getLocale()));
        }
    }

    private String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }
}
