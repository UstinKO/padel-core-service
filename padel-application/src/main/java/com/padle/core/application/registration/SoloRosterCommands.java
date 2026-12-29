package com.padle.core.application.registration;

import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.application.registration.SoloRoster.Board;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Found;
import com.padle.core.application.registration.SoloRoster.Kind;
import com.padle.core.application.registration.SoloRoster.Impact;
import com.padle.core.application.registration.SoloRoster.Participant;
import com.padle.core.application.registration.SoloRoster.Preview;
import com.padle.core.application.registration.SoloRoster.Result;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import com.padle.core.application.registration.SoloRosterOperations.NewOperation;
import com.padle.core.application.registration.SoloRosterPayments.Payment;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SoloRosterCommands {
    public interface Notices {
        void pairRegistered(TournamentRegistrations.View main, TournamentRegistrations.View partner, TournamentCard event);
        void updated(PairRegistration row, TournamentCard event);
        void removed(PairRegistration row, TournamentCard event);
    }

    /** Совместимый формат ранее сохранённых предварительных состояний и результатов команд. */
    public interface OperationJson {
        String encode(Object value);
        Result decodeResult(String value);
    }

    private final TournamentCardStore events;
    private final PairRegistrations registrations;
    private final TournamentRegistrations placements;
    private final SoloRosterPayments payments;
    private final PairRegistrationCommand pairs;
    private final SoloRosterPlayers rosterPlayers;
    private final SoloRosterTeams teams;
    private final SoloRosterOperations operations;
    private final PairProposalResponses proposals;
    private final RegistrationCancellations cancellations;
    private final PairRosterChanges rosterChanges;
    private final Notices notices;
    private final SoloRosterTeamStore teamStore;
    private final OperationJson json;
    private final ManagedPairs managed;
    private final RosterParticipants people;
    private final PairBookingTerms bookingTerms;

    private record Audit(List<Participant> participants, Impact impact) {}

    private record Prepared(TournamentCard event, Command command, List<PairRegistration> rows,
                            Optional<PairRegistration> source, Optional<PairRegistration> partner,
                            Optional<Profile> candidate, Optional<ManagedPairs.Change> change) {}

    public Board board(long eventId, Consumer<TournamentAccessContext> authorize) {
        var event = authorized(eventId, authorize, false);
        var rows = registrations.orderedRoster(eventId);
        return new Board(rows.stream().filter(PairRegistration::isRosterSingle).map(people::participant).toList(),
                rows.stream().filter(row -> !Boolean.TRUE.equals(row.getIsActive()) && row.getPartner() == null)
                        .map(people::participant).toList(), operations.history(eventId),
                people.pairs(event, rows), people.departures(eventId, rows));
    }

    public List<Found> search(long eventId, Consumer<TournamentAccessContext> authorize, String query) {
        authorized(eventId, authorize, false);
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

    public Preview preview(long eventId, Consumer<TournamentAccessContext> authorize, Command command) {
        return preview(prepare(authorized(eventId, authorize, false), command));
    }

    @Transactional
    public Result apply(long eventId, Long ownerId, Consumer<TournamentAccessContext> authorize, Command command) {
        var event = authorized(eventId, authorize, true);
        if (command == null || command.action() == null || command.requestId() == null || ownerId == null) {
            throw new SoloRosterException("solo.error.invalid");
        }
        String hash = command.action().fullPair() ? digest(ownerId + ":" + json.encode(command)) : requestHash(command);
        var replay = operations.find(eventId, command.requestId());
        if (replay.isPresent()) {
            var saved = replay.orElseThrow();
            if (!saved.hash().equals(hash)) throw new SoloRosterException("solo.error.request");
            return json.decodeResult(saved.result());
        }
        rosterPlayers.lock(command.player());
        var prepared = prepare(event, command);
        var preview = preview(prepared);
        if (!Objects.equals(command.expectedState(), preview.state())) throw new SoloRosterException("solo.error.stale");
        if (preview.levelOverrideRequired() && !command.overrideLevel()) throw new SoloRosterException("solo.error.level");
        String before = json.encode(preview.participants());
        Result result = switch (command.action()) {
            case ADD -> add(prepared);
            case PAIR -> pair(prepared);
            case REMOVE -> remove(prepared, ownerId, preview.impact());
            default -> managed.apply(event, command, prepared.change().orElseThrow(), ownerId);
        };
        var changed = registrations.roster(eventId).stream()
                .filter(row -> Objects.equals(row.getId(), result.registrationId())
                        || Objects.equals(row.getId(), result.partnerRegistrationId())
                        || Objects.equals(row.getId(), command.registrationId()))
                .map(people::participant).toList();
        operations.save(new NewOperation(eventId, command.requestId(), ownerId, command.action(), hash,
                json.encode(result), before, json.encode(preview.impact() == null ? changed : new Audit(changed, preview.impact()))));
        return result;
    }

    private TournamentCard authorized(long id, Consumer<TournamentAccessContext> authorize, boolean lock) {
        var event = (lock ? events.lock(id) : events.find(id))
                .orElseThrow(() -> new SoloRosterException("solo.error.event"));
        authorize.accept(event.accessContext());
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
        if (command.action().fullPair()) {
            var change = managed.prepare(event, command, rows);
            return new Prepared(event, command, rows, Optional.of(change.source()), Optional.of(change.partner()),
                    change.newcomer(), Optional.of(change));
        }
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

        if (command.action() == Action.PAIR) {
            var first = source.orElseThrow();
            partner.ifPresent(other -> validatePlaces(first, other));
            if (partner.filter(other -> preferOther(first, other)).isPresent()) {
                people.checkIncoming(partner.orElseThrow(), first.getPlayer().id(), rows);
            } else if (first.isConfirmed() || first.hasAcceptedPairTerms()) {
                candidate.map(Profile::id).ifPresent(id -> people.checkIncoming(first, id, rows));
            }
        }
        var prepared = new Prepared(event, command, rows, source, partner, candidate, Optional.empty());
        if (command.action() != Action.ADD || active(rows, candidate.orElseThrow().id()).isEmpty()) {
            teams.guard(event.id(), participants(prepared).stream().map(Participant::playerId).filter(Objects::nonNull).toList());
        }
        return prepared;
    }

    private boolean preferOther(PairRegistration source, PairRegistration other) {
        return other.hasAcceptedPairTerms()
                || !source.hasAcceptedPairTerms() && other.isConfirmed() && !source.isConfirmed();
    }

    private void validatePlaces(PairRegistration source, PairRegistration other) {
        if (source.hasAcceptedPairTerms() && other.hasAcceptedPairTerms()
                || source.isConfirmed() && other.hasAcceptedPairTerms() && !other.isConfirmed()
                || other.isConfirmed() && source.hasAcceptedPairTerms() && !source.isConfirmed()) {
            throw new SoloRosterException("pair.roster.conflict");
        }
    }

    private Preview preview(Prepared prepared) {
        var command = prepared.command();
        var subjects = participants(prepared);
        var source = prepared.source();
        Impact impact = prepared.change().isPresent() ? prepared.change().orElseThrow().impact() : null;
        if (command.action() == Action.REMOVE && source.filter(PairRegistration::hasAcceptedPairTerms).isPresent()) {
            var row = source.orElseThrow();
            if (!bookingTerms.isCancellable(prepared.event())) throw new SoloRosterException("pair.roster.started");
            impact = new Impact(row.getPosition(), row.queueTime(), row.isConfirmed(), false, false,
                    bookingTerms.cancellationFor(row.getId()), null);
        }
        var existing = command.action() == Action.ADD ? active(prepared.rows(), prepared.candidate().orElseThrow().id())
                : Optional.<PairRegistration>empty();
        String status = switch (command.action()) {
            case ADD -> existing.map(row -> row.getStatus().name())
                    .orElse(command.kind() == Kind.SEARCH ? "SOLO_SEARCH" : "SOLO_ADD_LATER");
            case REMOVE, CANCEL_PAIR, REPORTED_PAIR -> "CANCELLED";
            case REPLACE, SPLIT, WITHDRAW, REPORTED_EXIT -> source.orElseThrow().getStatus().name();
            case PAIR -> pairs.previewPairStatus(prepared.event(), pairRows(prepared)).name();
        };
        var fields = prepared.event().fields();
        boolean override = prepared.candidate().isPresent() && existing.isEmpty() && fields.categoriaNivel() != Nivel.TODOS
                && subjects.stream().skip(command.action() == Action.REPLACE ? 1 : 0).anyMatch(person -> TournamentLevelPolicy.evaluate(fields.tipo(), fields.categoriaNivel(),
                Nivel.valueOf(person.level())).verdict() != TournamentLevelPolicy.Verdict.ALLOWED);
        var c = new Command(command.requestId(), command.action(), command.registrationId(),
                command.partnerRegistrationId(), command.player(), command.kind(), false, null);
        var version = digest(state(prepared) + json.encode(c) + json.encode(impact) + json.encode(subjects));
        return new Preview(version, subjects, status, override, existing.isEmpty() ? null : existing.orElseThrow().getId(),
                existing.map(this::pairName).orElse(""), impact);
    }

    private List<Participant> participants(Prepared prepared) {
        return switch (prepared.command().action()) {
            case WITHDRAW, REPORTED_EXIT, CANCEL_PAIR, REPORTED_PAIR, SPLIT ->
                    List.of(people.participant(prepared.source().orElseThrow()), people.participant(prepared.partner().orElseThrow()));
            case REPLACE -> List.of(people.participant(prepared.source().orElseThrow()),
                    people.participant(prepared.partner().orElseThrow()),
                    prepared.change().orElseThrow().single().map(people::participant)
                        .orElseGet(() -> candidate(prepared.candidate().orElseThrow())));
            case REMOVE -> List.of(people.participant(prepared.source().orElseThrow()));
            case ADD -> {
                var player = prepared.candidate().orElseThrow();
                yield List.of(active(prepared.rows(), player.id()).map(people::participant).orElseGet(() -> candidate(player)));
            }
            case PAIR -> List.of(people.participant(prepared.source().orElseThrow()), prepared.partner().map(people::participant)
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
        boolean swap = preferOther(source, other);
        var first = swap ? other : source;
        var second = swap ? source : other;
        long tournamentId = prepared.event().id();
        boolean held = first.isConfirmed();
        boolean imported = teams.imported(tournamentId);
        UUID booking = (held || first.hasAcceptedPairTerms()) && first.getPairBookingId() != null ? first.getPairBookingId() : prepared.command().requestId();
        var queued = Stream.of(first.queueTime(), second.queueTime()).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        Integer position = held ? first.getPosition() : Integer.valueOf(placements.nextWaitlistPosition(tournamentId));

        people.retag(first, booking);
        people.retag(second, booking);
        attach(first, second.getPlayer(), first.getPlayer().id(), booking, queued, position, held);
        attach(second, first.getPlayer(), first.getPlayer().id(), booking, queued, position, held);
        if (first.hasAcceptedPairTerms()) {
            second.setTerms(first.getTerms());
            second.setPairBookedBy(first.getPairBookedBy());
        }
        registrations.savePair(first, second);
        rosterChanges.processWaitlist(tournamentId);

        var main = registrations.find(first.getId()).orElseThrow();
        var partner = registrations.find(second.getId()).orElseThrow();
        teams.pair(main, partner, imported);
        if (main.isInWaitlist()) {
            var mainView = main.view();
            var partnerView = partner.view();
            notices.pairRegistered(mainView, partnerView, prepared.event());
        }
        return result(prepared.command(), main, Optional.of(partner), false);
    }

    private Result remove(Prepared prepared, Long ownerId, Impact impact) {
        var source = prepared.source().orElseThrow();
        var event = prepared.event();
        teams.remove(event.id(), List.of(source.getPlayer().id()));
        if (impact != null) {
            rosterChanges.cancelByManager(event, List.of(source),
                    CancellationContext.organizer(CancellationHistory.ActorKind.OWNER, ownerId, Scope.PAIR, ""),
                    impact.settlement());
            return result(prepared.command(), registrations.find(source.getId()).orElseThrow(), Optional.empty(), false);
        }
        cancellations.cancel(List.of(Candidate.from(source.view())),
                CancellationContext.organizer(CancellationHistory.ActorKind.OWNER, ownerId, Scope.PARTICIPANT, ""), "ORGANIZER_REMOVAL");
        rosterChanges.processWaitlist(event.id());

        var row = registrations.find(source.getId()).orElseThrow();
        notices.removed(row, event);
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
        return digest(json.encode(new Command(command.requestId(), command.action(), command.registrationId(),
                command.partnerRegistrationId(), command.player(), command.kind(), command.overrideLevel(), null)));
    }

    private String state(Prepared prepared) {
        var rows = prepared.rows().stream().sorted(Comparator.comparing(PairRegistration::getId)).map(row ->
                List.of(row.getId(), row.getStatus(), String.valueOf(row.getPairBookingId()), String.valueOf(row.getUpdatedAt()),
                        String.valueOf(row.getPairBookedBy()), String.valueOf(row.getTerms()),
                        Boolean.TRUE.equals(row.getIsActive()), String.valueOf(row.getPartner() == null ? null : row.getPartner().id()),
                        Boolean.TRUE.equals(row.getAttended()), String.valueOf(row.getPlayer().nivelJugador()))).toList();
        var money = payments.forTournament(prepared.event().id()).stream().sorted(Comparator.comparing(Payment::id))
                .map(payment -> List.of(payment.id(), String.valueOf(payment.updatedAt()), String.valueOf(payment.pairBookingId()),
                        payment.status(), payment.amount(), payment.currency())).toList();
        var games = teamStore.matches(prepared.event().id()).stream()
                .map(match -> List.of(match.id(), match.status(), String.valueOf(match.updatedAt()))).toList();
        var fields = prepared.event().fields();
        return digest(json.encode(List.of(fields.estado(), fields.cupoMax(), String.valueOf(prepared.event().updatedAt()),
                fields.tipo(), fields.categoriaNivel(), fields.generoFormato(), rows, money, games,
                teamStore.teams(prepared.event().id()).stream().sorted(Comparator.comparing(SoloRosterTeamStore.Team::id)).toList(),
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
