package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.CancellationHistory;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.application.registration.PlayerEventOverview.*;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.PlayerEventsMapper;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.PlayerEventRegistrations;
import com.padle.core.application.registration.PlayerEventRegistrations.ActivePayment;
import com.padle.core.application.registration.PlayerEventRegistrations.Registration;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerEventsService {
    private static final Comparator<Entry> BY_START = Comparator.comparing((Entry entry) -> entry.event().startsAt())
            .thenComparing(Entry::registrationId);

    private final PlayerEventRegistrations registrations;
    private final InternalClubReadPort clubReads;
    private final RegistrationCancellationHistory cancellationHistory;
    private final PlayerParticipationReviews participation;
    private final ParticipationRequestStore requests;
    private final TournamentService registrationService;
    private final PlayerEventsMapper mapper;

    public PlayerEventOverview overview(long playerId) {
        var rows = registrations.forPlayer(playerId);
        if (rows.isEmpty()) return new PlayerEventOverview(List.of(), List.of());

        var clubsById = clubReads.findByIds(rows.stream().map(row -> row.tournament().clubId()).distinct().toList());
        var paymentsByRow = registrations.activePayments(rows.stream().map(Registration::id).toList())
                .stream().collect(Collectors.groupingBy(ActivePayment::registrationId));
        var historyByEvent = cancellationHistory.forPlayer(playerId, rows.stream()
                        .map(row -> row.tournament().id()).distinct().toList()).stream()
                .collect(Collectors.groupingBy(CancellationHistory.Entry::tournamentId));
        var reviewsByEvent = participation.current(playerId).stream()
                .collect(Collectors.groupingBy(Review::tournamentId));

        var timeline = rows.stream()
                .map(row -> timelineEntry(row, clubsById, historyByEvent, reviewsByEvent, paymentsByRow)).toList();
        var upcoming = timeline.stream().filter(TimelineEntry::upcoming)
                .map(TimelineEntry::entry).sorted(BY_START).toList();
        var history = timeline.stream().flatMap(this::historyEntries).sorted(BY_START.reversed()).toList();
        return new PlayerEventOverview(upcoming, history);
    }

    private TimelineEntry timelineEntry(Registration row, Map<Long, ClubDetails> clubs,
                                        Map<Long, List<CancellationHistory.Entry>> history,
                                        Map<Long, List<Review>> reviews, Map<Long, List<ActivePayment>> payments) {
        var tournament = row.tournament();
        var event = mapper.event(tournament, clubs.get(tournament.clubId()));
        var cancellations = history.getOrDefault(event.id(), List.of());
        boolean open = upcoming(row, event.startsAt());
        return new TimelineEntry(entry(row, event, open, payments.getOrDefault(row.id(), List.of()),
                reviews.getOrDefault(event.id(), List.of()), cancellations), open, cancellations);
    }

    private Stream<Entry> historyEntries(TimelineEntry item) {
        if (!item.upcoming()) return Stream.of(item.entry());
        if (item.cancellations().isEmpty()) return Stream.empty();
        return Stream.of(previousCancellation(item.entry(), item.cancellations()));
    }

    private record TimelineEntry(Entry entry, boolean upcoming, List<CancellationHistory.Entry> cancellations) {}

    private Entry entry(Registration row, Event event, boolean open, List<ActivePayment> payments,
                        List<Review> reviews, List<CancellationHistory.Entry> cancellations) {
        var payment = payments.stream()
                .filter(candidate -> PaymentService.isOwnPayment(
                        candidate.pairBookingId(), candidate.notes(), row.pairBookingId()))
                .findFirst();
        var paymentStatus = payment.isPresent() ? payment.orElseThrow().status() : null;
        var ownParticipation = reviews.stream().filter(review -> !review.delegated())
                .findFirst().map(Review::status).orElse(ParticipationStatus.NOT_REQUIRED);
        var mode = mode(row);
        return new Entry(event, row.id(), row.cancellationVersion(), row.status(), mode, partnerName(row),
                mode != Mode.INDIVIDUAL && row.status() != RegistrationStatus.CONFIRMED && !cancelled(row)
                        ? row.queueTime() : null,
                row.waitlistPosition(), ownParticipation, reviews.stream().map(this::participation).toList(),
                row.replacementNeeded(), row.replacementSearch(), Boolean.TRUE.equals(row.shareContacts()),
                paymentStatus, open ? availableActions(row) : List.of(), open ? List.of() : cancellations,
                open && !row.acceptedTerms() && !LocalDateTime.now().isBefore(row.tournament().effectiveDeadlineCancelacion()));
    }

    private Entry previousCancellation(Entry entry, List<CancellationHistory.Entry> cancellations) {
        return new Entry(entry.event(), entry.registrationId(), entry.version(),
                RegistrationStatus.CANCELLED, null, null, null, null, ParticipationStatus.NOT_REQUIRED,
                List.of(), false, false, false, null, List.of(), cancellations, false);
    }

    @Transactional
    public void withdraw(long playerId, long registrationId, long version) {
        var row = lockOwned(playerId, registrationId);
        if (cancelled(row) && row.cancellationVersion() > 0 && row.cancellationVersion() - 1 == version) {
            return;
        }
        requireAction(row, version, Action.WITHDRAW);
        registrationService.cancelRegistration(row.tournament().id(), playerId, null, version);
    }

    @Transactional
    public void withdrawTelegram(long playerId, long registrationId, long version, long expectedStart) {
        var row = lockOwned(playerId, registrationId);
        if (mapper.startsAt(row.tournament()).toEpochSecond() != expectedStart) {
            throw new AccountException(HttpStatus.CONFLICT, "PLAYER_EVENT_ACTION_UNAVAILABLE");
        }
        requireAction(row, version, Action.WITHDRAW);
        if (Boolean.TRUE.equals(row.isDoubleRegistration())
                && !registrations.hasActivePairPartner(row.tournament().id(), row.id())) {
            throw new AccountException(HttpStatus.CONFLICT, "PLAYER_EVENT_ACTION_UNAVAILABLE");
        }
        registrationService.cancelRegistration(row.tournament().id(), playerId, null, version);
    }

    @Transactional
    public boolean declineClinicTelegram(long playerId, long registrationId, long version, long expectedStart) {
        var row = lockOwned(playerId, registrationId);
        var event = row.tournament();
        var start = mapper.startsAt(event);
        if (event.tipo() != TournamentType.PADEL_CLINIC || event.modalidad() != Modalidad.INDIVIDUAL
                || row.status() != RegistrationStatus.CONFIRMED || !Objects.equals(row.cancellationVersion(), version)
                || !upcoming(row, start) || start.toEpochSecond() != expectedStart) {
            throw notFound();
        }
        var request = requests.findCurrent(registrationId)
                .filter(value -> value.trigger() == ParticipationRequestStore.Trigger.ORGANIZER
                        && value.registrationVersion() == version
                        && (value.status() == ParticipationStatus.PENDING || value.status() == ParticipationStatus.CONFIRMED))
                .orElseThrow(PlayerEventsService::notFound);
        if (!availableActions(row).contains(Action.WITHDRAW)) {
            return false;
        }
        registrationService.cancelRegistration(event.id(), playerId, null, version);
        requests.respond(request.id(), ParticipationStatus.DECLINED, playerId, OffsetDateTime.now());
        return true;
    }

    @Transactional
    public void changeContactVisibility(long playerId, long registrationId, long version, boolean shareContacts) {
        var row = lockOwned(playerId, registrationId);
        requireAction(row, version, Action.CHANGE_CONTACT_VISIBILITY);
        registrations.updateContactVisibility(row.id(), shareContacts);
    }

    private Registration lockOwned(long playerId, long registrationId) {
        return registrations.lockOwned(playerId, registrationId).orElseThrow(PlayerEventsService::notFound);
    }

    private void requireAction(Registration row, long version, Action action) {
        if (!Objects.equals(row.cancellationVersion(), version)
                || !upcoming(row, mapper.startsAt(row.tournament())) || !availableActions(row).contains(action)) {
            throw new AccountException(HttpStatus.CONFLICT, "PLAYER_EVENT_ACTION_UNAVAILABLE");
        }
    }

    private List<Action> availableActions(Registration row) {
        var tournament = row.tournament();
        boolean withinPairCancellationWindow = PairTermsService.isCancellable(tournament.modalidad(),
                tournament.fechaInicio(), tournament.horaInicio(), tournament.isActive(), tournament.estado());
        boolean cancellablePair = mode(row) == Mode.PAIR && withinPairCancellationWindow;
        boolean canWithdraw = row.acceptedTerms()
                ? cancellablePair && registrations.hasActivePairPartner(tournament.id(), row.id())
                : LocalDateTime.now().isBefore(tournament.effectiveDeadlineCancelacion());
        return Stream.of(
                        cancellablePair ? Action.CANCEL_PAIR : null,
                        canWithdraw ? Action.WITHDRAW : null,
                        row.status() == RegistrationStatus.SOLO_SEARCH || row.replacementNeeded()
                                ? Action.CHANGE_CONTACT_VISIBILITY : null,
                        row.replacementNeeded() && withinPairCancellationWindow ? Action.SEARCH_REPLACEMENT : null)
                .filter(Objects::nonNull).toList();
    }

    private boolean upcoming(Registration row, OffsetDateTime start) {
        var event = row.tournament();
        return Boolean.TRUE.equals(row.isActive()) && !cancelled(row) && Boolean.TRUE.equals(event.isActive())
                && event.estado() != TournamentStatus.CANCELADO && event.estado() != TournamentStatus.FINALIZADO
                && start.isAfter(OffsetDateTime.now());
    }

    private boolean cancelled(Registration row) {
        return row.status() == RegistrationStatus.CANCELLED;
    }

    private Mode mode(Registration row) {
        if (row.tournament().modalidad() != Modalidad.DOBLES) return Mode.INDIVIDUAL;
        return Boolean.TRUE.equals(row.isDoubleRegistration()) ? Mode.PAIR : Mode.SOLO;
    }

    private String partnerName(Registration row) {
        return Optional.ofNullable(row.partnerName()).orElseGet(() -> {
            var name = Stream.of(row.partnerFirstName(), row.partnerLastName())
                    .filter(Objects::nonNull).map(String::strip).filter(part -> !part.isEmpty())
                    .collect(Collectors.joining(" "));
            return name.isEmpty() ? null : name;
        });
    }

    private Participation participation(Review review) {
        var actions = Stream.of(review.canRespond() ? ParticipationAction.CONFIRM : null, review.canDecline() ? ParticipationAction.DECLINE : null)
                .filter(Objects::nonNull).toList();
        return new Participation(review.requestId(), review.playerName(), review.status(), review.delegated(), actions);
    }

    private static AccountException notFound() {
        return new AccountException(HttpStatus.NOT_FOUND, "PLAYER_EVENT_NOT_FOUND");
    }
}
