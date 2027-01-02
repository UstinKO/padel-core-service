package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.application.registration.PairRegistration.Terms;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Сохраняет состав пары внутри транзакции после блокировки турнира. */
public class PairRegistrationCommand {
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final PairRegistrations pairs;
    private final PairProposalResponses proposalResponses;

    public PairRegistrationCommand(TournamentCardStore tournaments, TournamentRegistrations registrations,
                                   PairRegistrations pairs, PairProposalResponses proposalResponses) {
        this.tournaments = tournaments;
        this.registrations = registrations;
        this.pairs = pairs;
        this.proposalResponses = proposalResponses;
    }

    public RegistrationStatus previewPairStatus(TournamentCard tournament, List<PairRegistration> pair) {
        if (pair.stream().anyMatch(PairRegistration::isConfirmed)) return RegistrationStatus.CONFIRMED;
        int available = tournament.fields().cupoMax() - Math.toIntExact(tournaments.occupiedPairCount(tournament.id()));
        var earliest = pair.stream().map(PairRegistration::queueTime).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        long smallestId = pair.stream().map(PairRegistration::getId).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(Long.MAX_VALUE);
        long ahead = readyReservePairs(tournament.id()).stream().filter(waiting -> waiting.stream()
                .noneMatch(row -> pair.stream().anyMatch(member -> Objects.equals(member.getId(), row.getId()))))
                .filter(waiting -> {
                    var time = waiting.stream().map(PairRegistration::queueTime).min(Comparator.naturalOrder()).orElseThrow();
                    long firstId = waiting.stream().mapToLong(PairRegistration::getId).min().orElseThrow();
                    return time.isBefore(earliest) || (time.equals(earliest) && firstId < smallestId);
                }).count();
        return ahead < available ? RegistrationStatus.CONFIRMED : RegistrationStatus.WAITLIST;
    }

    public void processWaitlist(TournamentCard tournament, Set<Long> deferred, Consumer<PairRegistration> admitted) {
        pairs.flushChanges();
        Long tournamentId = tournament.id();
        int occupied = Math.toIntExact(tournaments.occupiedPairCount(tournamentId));
        int waitingPosition = 1;
        for (var pair : readyReservePairs(tournamentId)) {
            if (occupied < tournament.fields().cupoMax() && pair.stream().noneMatch(row -> deferred.contains(row.getId()))) {
                pairs.admitPair(pair.stream().map(PairRegistration::getId).toList(), ++occupied);
                pair.forEach(admitted);
            } else {
                for (var row : pair) pairs.setWaitlistPosition(row.getId(), waitingPosition);
                waitingPosition++;
            }
        }
        pairs.flushChanges();
    }

    private List<List<PairRegistration>> readyReservePairs(Long tournamentId) {
        var rows = pairs.reservePairs(tournamentId);
        var byPlayer = new HashMap<Long, PairRegistration>();
        rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()) && Boolean.TRUE.equals(row.getIsDoubleRegistration()))
                .forEach(row -> byPlayer.put(row.getPlayer().id(), row));
        return byPlayer.values().stream()
                .filter(row -> row.getPlayer().id() < row.getPartner().id())
                .filter(row -> Optional.ofNullable(byPlayer.get(row.getPartner().id()))
                        .map(other -> other.getPartner().id().equals(row.getPlayer().id())).orElse(false))
                .map(row -> List.of(row, byPlayer.get(row.getPartner().id())))
                .sorted(Comparator.<List<PairRegistration>, LocalDateTime>comparing(
                        pair -> pair.stream().map(PairRegistration::queueTime).min(Comparator.naturalOrder()).orElseThrow())
                        .thenComparing(pair -> Math.min(pair.get(0).getId(), pair.get(1).getId())))
                .toList();
    }

    public void reorderPairPositions(Long tournamentId) {
        var confirmed = pairs.confirmedInPositionOrder(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsDoubleRegistration()) && Boolean.TRUE.equals(row.getIsActive()))
                .toList();
        Map<Long, List<PairRegistration>> byPair = new LinkedHashMap<>();
        for (PairRegistration reg : confirmed) {
            Long key = reg.getMainPlayerId() != null ? reg.getMainPlayerId()
                    : reg.getPartner() == null ? reg.getPlayer().id()
                    : Math.min(reg.getPlayer().id(), reg.getPartner().id());
            byPair.computeIfAbsent(key, k -> new ArrayList<>()).add(reg);
        }

        int pairPosition = 1;
        for (List<PairRegistration> pairRegs : byPair.values()) {
            for (PairRegistration reg : pairRegs) {
                pairs.setPosition(reg.getId(), pairPosition);
            }
            pairPosition++;
        }
    }

    public Enrollment enroll(TournamentCard event, Profile mainPlayer, Profile partner, Optional<Terms> terms) {
        long occupied = tournaments.occupiedPairCount(event.id());
        var placement = occupied < event.fields().cupoMax() ? Placement.confirmed((int) occupied + 1)
                : Placement.waiting(registrations.nextWaitlistPosition(event.id()));
        var bookingId = UUID.randomUUID();
        var bookedAt = LocalDateTime.now();
        var main = newMember(event, mainPlayer, partner, mainPlayer.id(), bookingId, bookedAt, placement);
        var teammate = newMember(event, partner, mainPlayer, mainPlayer.id(), bookingId, bookedAt, placement);
        terms.ifPresent(accepted -> {
            main.setTerms(accepted);
            teammate.setTerms(accepted);
        });

        var savedPartner = pairs.saveOrReactivate(teammate);
        var savedMain = pairs.saveOrReactivate(main);
        return new Enrollment(savedMain, savedPartner, placement);
    }

    public PairRegistration enrollSolo(TournamentCard event, Profile player, RegistrationStatus status,
                                       boolean shareContacts) {
        var candidate = PairRegistration.builder()
                .tournament(event)
                .player(player)
                .status(status)
                .queuedAt(LocalDateTime.now())
                .isActive(true)
                .isDoubleRegistration(false)
                .shareContacts(shareContacts)
                .partnerActionToken(PartnerActionTokens.generate())
                .build();
        return pairs.saveOrReactivate(candidate);
    }

    public Members addPartner(PairRegistration solo, Profile profile, Optional<PairRegistration> existingSolo,
                              boolean keepConfirmedPlace, Optional<Terms> terms) {
        var tournament = solo.getTournament();
        var partner = existingSolo.orElseGet(() -> PairRegistration.builder()
                .tournament(tournament).player(profile).isActive(true).build());
        var bookingId = solo.getPairBookingId() == null ? UUID.randomUUID() : solo.getPairBookingId();
        var bookedBy = solo.getPairBookedBy() == null ? solo.getPlayer().id() : solo.getPairBookedBy();
        linkQueuedPair(solo, partner, bookingId, bookedBy);
        terms.ifPresent(solo::setTerms);

        if (keepConfirmedPlace) {
            partner.confirm();
            partner.setPosition(solo.getPosition());
        } else {
            moveToWaitlist(solo, partner, registrations.nextWaitlistPosition(tournament.id()));
        }

        var savedMain = pairs.save(solo);
        copyAcceptedTerms(solo, partner);
        var savedPartner = pairs.saveOrReactivate(partner);
        return new Members(savedMain, savedPartner);
    }

    public void returnToWaitlist(long tournamentId, List<Long> registrationIds) {
        var queuedAt = LocalDateTime.now();
        pairs.returnPairToWaitlist(registrationIds, registrations.nextWaitlistPosition(tournamentId), queuedAt);
    }

    public boolean admitFromWaitlist(TournamentCard event, List<Long> registrationIds) {
        long occupied = tournaments.occupiedPairCount(event.id());
        if (occupied >= event.fields().cupoMax()) {
            return false;
        }
        pairs.admitPair(registrationIds, Math.toIntExact(occupied) + 1);
        return true;
    }

    public Optional<Members> findPairableSolos(long tournamentId, long firstId, long secondId) {
        return findPairableSolo(tournamentId, firstId)
                .flatMap(first -> findPairableSolo(tournamentId, secondId)
                        .map(second -> new Members(first, second)));
    }

    private Optional<PairRegistration> findPairableSolo(long tournamentId, long registrationId) {
        return pairs.find(registrationId)
                .filter(row -> row.getTournament().id().equals(tournamentId))
                .filter(PairRegistration::isPairableSolo);
    }

    public void queuePairFromSolo(PairRegistration main, PairRegistration partner, Long bookedBy) {
        var bookingId = UUID.randomUUID();
        int position = registrations.nextWaitlistPosition(main.getTournament().id());
        linkQueuedPair(main, partner, bookingId, bookedBy);
        moveToWaitlist(main, partner, position);
        pairs.savePair(main, partner);
    }

    public void linkPair(PairRegistration main, PairRegistration partner, UUID bookingId) {
        long mainPlayerId = main.getPlayer().id();
        linkMember(main, partner.getPlayer(), mainPlayerId, bookingId);
        linkMember(partner, main.getPlayer(), mainPlayerId, bookingId);
    }

    private void linkQueuedPair(PairRegistration main, PairRegistration partner, UUID bookingId, Long bookedBy) {
        LocalDateTime queuedAt = Stream.of(main.queueTime(), partner.queueTime()).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        linkPair(main, partner, bookingId);
        main.setPairBookedBy(bookedBy);
        partner.setPairBookedBy(bookedBy);
        main.setQueuedAt(queuedAt);
        partner.setQueuedAt(queuedAt);
    }

    private static void moveToWaitlist(PairRegistration main, PairRegistration partner, int position) {
        main.moveToWaitlist(position);
        partner.moveToWaitlist(position);
    }

    private static PairRegistration newMember(TournamentCard tournament, Profile player, Profile partner,
                                              long mainPlayerId, UUID bookingId, LocalDateTime bookedAt,
                                              Placement placement) {
        var row = PairRegistration.builder()
                .tournament(tournament)
                .player(player)
                .registrationDate(bookedAt)
                .queuedAt(bookedAt)
                .isActive(true)
                .pairBookedBy(mainPlayerId)
                .status(placement.status())
                .position(placement.position())
                .waitlistPosition(placement.waitlistPosition())
                .build();
        setPartner(row, partner, mainPlayerId, bookingId);
        return row;
    }

    private void linkMember(PairRegistration row, Profile partner, long mainPlayerId, UUID bookingId) {
        setPartner(row, partner, mainPlayerId, bookingId);
        proposalResponses.record(row.getPartnerRegistrationToken(), Response.PAIR_FORMED);
        row.setReplacementSearch(false);
        row.setPartnerRegistrationToken(null);
        row.setPartnerTokenExpiry(null);
        row.setPairProposerRegId(null);
        row.setPartnerActionToken(null);
    }

    private static void setPartner(PairRegistration row, Profile partner, long mainPlayerId, UUID bookingId) {
        row.setPartnerDetails(partner);
        row.setIsDoubleRegistration(true);
        row.setMainPlayerId(mainPlayerId);
        row.setPairBookingId(bookingId);
    }

    public static void copyAcceptedTerms(PairRegistration main, PairRegistration partner) {
        if (main.hasAcceptedPairTerms()) {
            partner.setTerms(main.getTerms());
        }
    }

    public record Enrollment(PairRegistration main, PairRegistration partner, Placement placement) {}

    public record Members(PairRegistration main, PairRegistration partner) {}
}
