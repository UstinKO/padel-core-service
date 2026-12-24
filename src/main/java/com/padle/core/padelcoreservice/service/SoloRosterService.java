package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.TournamentLevelPolicy;

import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.SoloRosterOperations;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import com.padle.core.application.registration.SoloRosterOperations.NewOperation;
import com.padle.core.application.registration.SoloRosterPayments;
import com.padle.core.application.registration.SoloRosterPayments.Payment;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.registration.SoloRoster.Board;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Found;
import com.padle.core.application.registration.SoloRoster.Kind;
import com.padle.core.application.registration.SoloRoster.Money;
import com.padle.core.application.registration.SoloRoster.Participant;
import com.padle.core.application.registration.SoloRoster.Preview;
import com.padle.core.application.registration.SoloRoster.Result;
import com.padle.core.application.registration.SoloRosterException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SoloRosterService {
    private final TournamentCardStore events;
    private final PairRegistrations registrations;
    private final TournamentRegistrations placements;
    private final SoloRosterPayments payments;
    private final TournamentAccessService access;
    private final TournamentService tournaments;
    private final SoloRosterPlayers rosterPlayers;
    private final SoloRosterTeams teams;
    private final SoloRosterOperations operations;
    private final PairProposalResponses proposals;
    private final RegistrationCancellationService cancellations;
    private final TournamentNotificationService notifications;
    private final EmailService email;
    private final SoloRosterTeamStore teamStore;
    private final ObjectMapper json;

    private record Prepared(TournamentCard event, Command command, List<PairRegistration> rows,
                            Optional<PairRegistration> source, Optional<PairRegistration> partner,
                            Optional<Profile> candidate) {}

    public Board board(long eventId, Owner owner) {
        authorized(eventId, owner, false);
        var rows = registrations.orderedRoster(eventId);
        return new Board(rows.stream().filter(PairRegistration::isRosterSingle).map(this::participant).toList(),
                rows.stream().filter(row -> !Boolean.TRUE.equals(row.getIsActive()) && row.getPartner() == null)
                        .map(this::participant).toList(), operations.history(eventId));
    }

    public List<Found> search(long eventId, Owner owner, String query) {
        authorized(eventId, owner, false);
        if (query == null || query.strip().length() < 2 || query.length() > 100) return List.of();

        var rows = registrations.roster(eventId);
        return rosterPlayers.search(query).stream()
                .map(player -> {
                    var row = active(rows, player.id());
                    return new Found(player.id(), player.getNombreCompleto(), player.nivelJugador().name(),
                            row.isEmpty() ? null : row.orElseThrow().getId(),
                            row.map(PairRegistration::isRosterSingle).orElse(false),
                            row.map(this::pairName).orElse(""), row.map(r -> r.getStatus().name()).orElse(""),
                            player.playingSide());
                }).toList();
    }

    public Preview preview(long eventId, Owner owner, Command command) {
        return preview(prepare(authorized(eventId, owner, false), command));
    }

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public Result apply(long eventId, Owner owner, Command command) {
        var event = authorized(eventId, owner, true);
        String hash = requestHash(command);
        var replay = operations.find(eventId, command.requestId());
        if (replay.isPresent()) {
            var saved = replay.orElseThrow();
            if (!saved.hash().equals(hash)) throw new SoloRosterException("solo.error.request");
            return json.readValue(saved.result(), Result.class);
        }
        rosterPlayers.lock(command.player());
        var prepared = prepare(event, command);
        var preview = preview(prepared);
        if (!Objects.equals(command.expectedState(), preview.state())) throw new SoloRosterException("solo.error.stale");
        if (preview.levelOverrideRequired() && !command.overrideLevel()) throw new SoloRosterException("solo.error.level");
        String before = json.writeValueAsString(preview.participants());
        Result result = switch (command.action()) {
            case ADD -> add(prepared);
            case PAIR -> pair(prepared);
            case REMOVE -> remove(prepared, owner);
        };
        var changed = registrations.roster(eventId).stream()
                .filter(row -> Objects.equals(row.getId(), result.registrationId())
                        || Objects.equals(row.getId(), result.partnerRegistrationId()))
                .map(this::participant).toList();
        operations.save(new NewOperation(eventId, command.requestId(), owner.getId(), command.action(), hash,
                json.writeValueAsString(result), before, json.writeValueAsString(changed)));
        return result;
    }

    private TournamentCard authorized(long id, Owner owner, boolean lock) {
        if (owner == null || !Boolean.TRUE.equals(owner.getIsActive())) throw new AccessDeniedException("Forbidden");
        var event = (lock ? events.lock(id) : events.find(id))
                .orElseThrow(() -> new SoloRosterException("solo.error.event"));
        access.assertCanManage(owner, event.accessContext());
        if (event.fields().modalidad() != Modalidad.DOBLES) throw new SoloRosterException("solo.error.format");
        return event;
    }

    private Prepared prepare(TournamentCard event, Command command) {
        if (command == null || command.action() == null || command.requestId() == null) {
            throw new SoloRosterException("solo.error.invalid");
        }
        if (!Boolean.TRUE.equals(event.isActive())
                || Set.of(TournamentStatus.FINALIZADO, TournamentStatus.CANCELADO).contains(event.fields().estado())) {
            throw new SoloRosterException("solo.error.finished");
        }

        var rows = registrations.roster(event.id());
        var source = command.action() == Action.ADD ? Optional.<PairRegistration>empty()
                : Optional.of(requireSingle(rows, command.registrationId()));
        var partner = command.partnerRegistrationId() == null ? Optional.<PairRegistration>empty()
                : Optional.of(requireSingle(rows, command.partnerRegistrationId()));
        var candidate = command.action() == Action.REMOVE ? Optional.<Profile>empty()
                : partner.map(PairRegistration::getPlayer).or(() -> Optional.of(rosterPlayers.resolve(command.player())));
        if (command.action() != Action.PAIR && partner.isPresent()) throw new SoloRosterException("solo.error.invalid");
        if (command.action() == Action.ADD && command.kind() == null) throw new SoloRosterException("solo.error.invalid");
        if (command.action() == Action.PAIR && candidate.orElseThrow().id() != null) {
            var id = candidate.orElseThrow().id();
            if (source.orElseThrow().getPlayer().id().equals(id)) throw new SoloRosterException("solo.error.self");
            partner = active(rows, id);
            if (partner.isPresent() && !partner.orElseThrow().isRosterSingle()) {
                throw new SoloRosterException("solo.error.paired", pairName(partner.orElseThrow()));
            }
        }

        var prepared = new Prepared(event, command, rows, source, partner, candidate);
        if (command.action() != Action.ADD || active(rows, candidate.orElseThrow().id()).isEmpty()) {
            teams.guard(event.id(), participants(prepared).stream().map(Participant::playerId).filter(Objects::nonNull).toList());
        }
        return prepared;
    }

    private Preview preview(Prepared prepared) {
        var command = prepared.command();
        var people = participants(prepared);
        var existing = command.action() == Action.ADD ? active(prepared.rows(), prepared.candidate().orElseThrow().id())
                : Optional.<PairRegistration>empty();
        String status = switch (command.action()) {
            case ADD -> existing.map(row -> row.getStatus().name())
                    .orElse(command.kind() == Kind.SEARCH ? "SOLO_SEARCH" : "SOLO_ADD_LATER");
            case REMOVE -> "CANCELLED";
            case PAIR -> tournaments.previewPairStatus(prepared.event(), pairRows(prepared)).name();
        };
        var fields = prepared.event().fields();
        boolean override = command.action() != Action.REMOVE && existing.isEmpty() && fields.categoriaNivel() != Nivel.TODOS
                && people.stream().anyMatch(person -> TournamentLevelPolicy.evaluate(fields.tipo(), fields.categoriaNivel(),
                Nivel.valueOf(person.level())).verdict() != TournamentLevelPolicy.Verdict.ALLOWED);
        return new Preview(state(prepared), people, status, override, existing.isEmpty() ? null : existing.orElseThrow().getId(),
                existing.map(this::pairName).orElse(""));
    }

    private List<Participant> participants(Prepared prepared) {
        return switch (prepared.command().action()) {
            case REMOVE -> List.of(participant(prepared.source().orElseThrow()));
            case ADD -> {
                var player = prepared.candidate().orElseThrow();
                yield List.of(active(prepared.rows(), player.id()).map(this::participant).orElseGet(() -> candidate(player)));
            }
            case PAIR -> List.of(participant(prepared.source().orElseThrow()), prepared.partner().map(this::participant)
                    .orElseGet(() -> candidate(prepared.candidate().orElseThrow())));
        };
    }

    private List<PairRegistration> pairRows(Prepared prepared) {
        var other = prepared.partner().orElseGet(() -> PairRegistration.builder().player(prepared.candidate().orElseThrow())
                .status(RegistrationStatus.SOLO_ADD_LATER).queuedAt(LocalDateTime.now()).build());
        return List.of(prepared.source().orElseThrow(), other);
    }

    private Result add(Prepared prepared) {
        var player = rosterPlayers.materialize(prepared.candidate().orElseThrow());
        var existing = active(prepared.rows(), player.id());
        if (existing.isPresent()) return result(prepared.command(), existing.orElseThrow(), Optional.empty(), true);
        var row = newSolo(prepared.event(), player, prepared.command());
        return result(prepared.command(), row, Optional.empty(), false);
    }

    private Result pair(Prepared prepared) {
        var source = prepared.source().orElseThrow();
        var player = rosterPlayers.materialize(prepared.candidate().orElseThrow());
        var other = prepared.partner().orElseGet(() -> newSolo(prepared.event(), player, prepared.command()));
        boolean swap = other.isConfirmed() && !source.isConfirmed();
        var first = swap ? other : source;
        var second = swap ? source : other;
        long tournamentId = prepared.event().id();
        boolean held = first.isConfirmed();
        boolean imported = teams.imported(tournamentId);
        UUID booking = held && first.getPairBookingId() != null ? first.getPairBookingId() : prepared.command().requestId();
        var queued = Stream.of(first.queueTime(), second.queueTime()).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        Integer position = held ? first.getPosition() : Integer.valueOf(placements.nextWaitlistPosition(tournamentId));

        retag(first, booking);
        retag(second, booking);
        attach(first, second.getPlayer(), first.getPlayer().id(), booking, queued, position, held);
        attach(second, first.getPlayer(), first.getPlayer().id(), booking, queued, position, held);
        registrations.savePair(first, second);
        tournaments.processWaitlistForTournament(tournamentId);

        var main = registrations.find(first.getId()).orElseThrow();
        var partner = registrations.find(second.getId()).orElseThrow();
        teams.pair(main, partner, imported);
        if (main.isInWaitlist()) {
            var mainView = main.view();
            var partnerView = partner.view();
            AfterCommit.run(() -> notifications.sendPairRegistrationEmails(mainView, partnerView, prepared.event()));
        }
        return result(prepared.command(), main, Optional.of(partner), false);
    }

    private Result remove(Prepared prepared, Owner owner) {
        var source = prepared.source().orElseThrow();
        var event = prepared.event();
        teams.remove(event.id(), List.of(source.getPlayer().id()));
        cancellations.cancel(List.of(Candidate.from(source.view())),
                cancellations.organizer(owner, Scope.PARTICIPANT, ""), "ORGANIZER_REMOVAL");
        tournaments.processWaitlistForTournament(event.id());

        var row = registrations.find(source.getId()).orElseThrow();
        var player = row.getPlayer();
        var fields = event.fields();
        if (player.isGuestAccount()) {
            GuestPartnerNotice.forward(email, player, row.getPartner(), row.getPairBookedBy(), row.getMainPlayerId(),
                    fields.nombre(), GuestPartnerNotice.Kind.CANCELLED);
        } else {
            String date = fields.fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String time = fields.horaInicio().toString();
            AfterCommit.run(() -> email.sendRegistrationCancelledEmail(player.email(), player.nombre(),
                    fields.nombre(), date, time, "", null, player.locale()));
        }
        return result(prepared.command(), row, Optional.empty(), false);
    }

    private PairRegistration newSolo(TournamentCard event, Profile player, Command command) {
        var row = registrations.forPlayer(event.id(), player.id())
                .orElseGet(() -> PairRegistration.builder().tournament(event).player(player).build());
        if (Boolean.TRUE.equals(row.getIsActive()) && row.getId() != null) throw new SoloRosterException("solo.error.stale");
        row.setStatus(command.kind() == Kind.SEARCH ? RegistrationStatus.SOLO_SEARCH : RegistrationStatus.SOLO_ADD_LATER);
        row.setRegistrationDate(LocalDateTime.now());
        row.setQueuedAt(row.getRegistrationDate());
        row.setIsActive(true);
        row.setIsDoubleRegistration(false);
        row.setPartner(null);
        row.setMainPlayerId(null);
        row.setPairBookingId(command.requestId());
        row.setPairBookedBy(null);
        row.setPosition(null);
        row.setWaitlistPosition(null);
        row.setPartnerFirstName(null);
        row.setPartnerLastName(null);
        row.setPartnerPhone(null);
        row.setPartnerEmail(null);
        row.setPartnerTelegram(null);
        row.setReplacementSearch(false);
        row.setPartnerActionToken(UUID.randomUUID().toString());
        row.setPartnerRegistrationToken(null);
        row.setPartnerTokenExpiry(null);
        row.setPairProposerRegId(null);
        row.setTerms(null);
        return registrations.saveSolo(row);
    }

    private void attach(PairRegistration row, Profile partner, Long main, UUID booking,
                        LocalDateTime queued, Integer position, boolean held) {
        proposals.record(row.getPartnerRegistrationToken(), Response.PAIR_FORMED);
        row.setPartner(partner);
        row.setIsDoubleRegistration(true);
        row.setMainPlayerId(main);
        row.setPairBookingId(booking);
        row.setPartnerFirstName(partner.nombre());
        row.setPartnerLastName(partner.apellido());
        row.setPartnerPhone(partner.telefono());
        row.setPartnerEmail(partner.email());
        row.setPartnerTelegram(partner.telegramUsername());
        row.setPartnerActionToken(null);
        row.setPartnerRegistrationToken(null);
        row.setPartnerTokenExpiry(null);
        row.setPairProposerRegId(null);
        row.setReplacementSearch(false);
        row.setQueuedAt(queued);
        if (held) {
            row.confirm();
            row.setPosition(position);
        } else {
            row.moveToWaitlist(position);
        }
    }

    private void retag(PairRegistration row, UUID booking) {
        var ids = payments.forRegistration(row.getId()).stream().filter(payment -> ownActivePayment(row, payment))
                .map(Payment::id).toList();
        payments.setBooking(ids, booking);
    }

    private Participant participant(PairRegistration row) {
        var player = row.getPlayer();
        var money = payments.forRegistration(row.getId()).stream().filter(payment -> ownActivePayment(row, payment))
                .map(payment -> new Money(payment.id(), payment.amount(), payment.currency(), payment.status().name(),
                        payment.method() == null ? "" : payment.method().name(), payment.transactionId(), payment.notes()))
                .toList();
        return new Participant(row.getId(), player.id(), player.getNombreCompleto(), player.nivelJugador().name(),
                row.getStatus().name(), !row.isConfirmed(), Boolean.TRUE.equals(row.getAttended()), money, player.playingSide());
    }

    private boolean ownActivePayment(PairRegistration row, Payment payment) {
        return Boolean.TRUE.equals(payment.active())
                && PaymentService.isOwnPayment(payment.pairBookingId(), payment.notes(), row.getPairBookingId());
    }

    private Participant candidate(Profile player) {
        return new Participant(null, player.id(), player.getNombreCompleto(), player.nivelJugador().name(),
                "NEW", true, false, List.of(), player.playingSide());
    }

    private PairRegistration requireSingle(List<PairRegistration> rows, Long id) {
        return rows.stream().filter(row -> Objects.equals(row.getId(), id)).filter(PairRegistration::isRosterSingle)
                .findFirst().orElseThrow(() -> new SoloRosterException("solo.error.single"));
    }

    private Optional<PairRegistration> active(List<PairRegistration> rows, Long playerId) {
        return rows.stream().filter(row -> Objects.equals(row.getPlayer().id(), playerId))
                .filter(row -> Boolean.TRUE.equals(row.getIsActive())).findFirst();
    }

    private String pairName(PairRegistration row) {
        return row.getPlayer().getNombreCompleto() + (row.getPartner() == null ? "" : " / " + row.getPartner().getNombreCompleto());
    }

    private Result result(Command command, PairRegistration row, Optional<PairRegistration> partner, boolean existing) {
        return new Result(command.requestId(), row.getId(), partner.isEmpty() ? null : partner.orElseThrow().getId(),
                row.getStatus().name(), existing);
    }

    private String requestHash(Command command) {
        return digest(json.writeValueAsString(new Command(command.requestId(), command.action(), command.registrationId(),
                command.partnerRegistrationId(), command.player(), command.kind(), command.overrideLevel(), null)));
    }

    private String state(Prepared prepared) {
        var rows = prepared.rows().stream().sorted(Comparator.comparing(PairRegistration::getId)).map(row ->
                List.of(row.getId(), row.getStatus(), String.valueOf(row.getPairBookingId()), String.valueOf(row.getUpdatedAt()),
                        Boolean.TRUE.equals(row.getIsActive()), String.valueOf(row.getPartner() == null ? null : row.getPartner().id()),
                        Boolean.TRUE.equals(row.getAttended()), String.valueOf(row.getPlayer().nivelJugador()))).toList();
        var money = payments.forTournament(prepared.event().id()).stream().sorted(Comparator.comparing(Payment::id))
                .map(payment -> List.of(payment.id(), String.valueOf(payment.updatedAt()), String.valueOf(payment.pairBookingId()),
                        payment.status(), payment.amount(), payment.currency())).toList();
        var games = teamStore.matches(prepared.event().id()).stream()
                .map(match -> List.of(match.id(), match.status(), String.valueOf(match.updatedAt()))).toList();
        var fields = prepared.event().fields();
        return digest(json.writeValueAsString(List.of(fields.estado(), fields.cupoMax(), String.valueOf(prepared.event().updatedAt()),
                fields.tipo(), fields.categoriaNivel(), fields.generoFormato(), rows, money, games,
                prepared.candidate().map(player -> String.valueOf(player.id()) + ":" + player.nivelJugador()).orElse(""))));
    }

    private String digest(String source) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }
}
