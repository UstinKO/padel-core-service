package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;

import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.application.registration.SoloRoster.*;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import org.junit.jupiter.params.provider.ValueSource;
import com.padle.core.application.registration.SoloRosterException;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.persistence.conduct.bracket.Match;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.conduct.bracket.MatchType;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.SoloRosterOperations;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import com.padle.core.persistence.conduct.bracket.MatchRepository;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.concurrent.*;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.analytics.meta.enabled=false", "app.analytics.meta.access-token=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=", "spring.mail.password=",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
@AutoConfigureMockMvc
@Transactional
class SoloRosterIntegrationTest {
    @Autowired SoloRosterService service;
    @Autowired SoloRosterOperations operations;
    @Autowired SoloRosterTeams rosterTeams;
    @Autowired TournamentService tournamentService;
    @Autowired PaymentService paymentService;
    @Autowired TeamPlayoffService conduct;
    @Autowired TournamentRepository events;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired PlayerRepository players;
    @Autowired PaymentRepository payments;
    @Autowired ClubRepository clubs;
    @Autowired OwnerFixtures owners;
    @Autowired AmericanoTeamRepository teams;
    @Autowired AmericanoMatchRepository matches;
    @Autowired MatchRepository brackets;
    @Autowired AmericanoRoundRepository rounds;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entities;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean EmailService email;

    private Owner admin() { return owner(OwnerRole.SUPER_ADMIN); }
    private Owner owner(OwnerRole role) {
        return owners.saveAndFlush(Owner.builder().email(UUID.randomUUID()+"@example.test").password("test")
                .firstName("Учебный").lastName("Организатор").role(role).isActive(true).build());
    }
    private Tournament event(int capacity, Owner owner) {
        var club=clubs.saveAndFlush(Club.builder().nombre("Учебная площадка "+UUID.randomUUID()).isActive(true).build());
        return events.saveAndFlush(Tournament.builder().nombre("Проверка одиночных заявок")
                .ownerId(owner.getId()).clubId(club.getId()).fechaInicio(LocalDate.now().plusDays(1)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(capacity).precio(new BigDecimal("1000"))
                .moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("test@example.test").build());
    }
    private PlayerPadel player() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Участник").apellido(UUID.randomUUID().toString().substring(0,8))
                .email(UUID.randomUUID()+"@example.test").passwordHash("test").activo(true).emailConfirmado(true)
                .preferredLocale("es").nivelJugador(Nivel.C7).build());
    }
    private TournamentRegistration single(Tournament event, RegistrationStatus status) {
        var row=TournamentRegistration.builder().tournament(event).player(player()).status(status)
                .pairBookingId(UUID.randomUUID()).queuedAt(LocalDateTime.now().minusHours(1)).build();
        if(status==RegistrationStatus.CONFIRMED) {
            row.setIsDoubleRegistration(true);row.setMainPlayerId(row.getPlayer().getId());row.setPosition(1);
        }
        return registrations.saveAndFlush(row);
    }
    private Payment paid(TournamentRegistration row, String currency) {
        return payments.saveAndFlush(Payment.builder().registration(row).pairBookingId(row.getPairBookingId())
                .amount(new BigDecimal("1250.50")).currency(currency).status(PaymentStatus.PAID)
                .paymentMethod(PaymentMethod.BANK_TRANSFER).transactionId("receipt-"+row.getId()).notes("Оплата участника").build());
    }
    private Command pairing(TournamentRegistration a, TournamentRegistration b) {
        return new Command(UUID.randomUUID(),Action.PAIR,a.getId(),b.getId(),null,null,false,null);
    }
    private Command checked(Tournament e, Owner o, Command c) {
        return new Command(c.requestId(),c.action(),c.registrationId(),c.partnerRegistrationId(),c.player(),c.kind(),
                c.overrideLevel(),service.preview(e.getId(),o,c).state());
    }
    private Result apply(Tournament e, Owner o, Command c) {return service.apply(e.getId(),o,checked(e,o,c));}

    @Test
    void historyLimitDoesNotAffectReplayAndRequestIdsAreScopedToTournament() {
        var organizer = admin();
        long first = event(2, organizer).getId();
        long second = event(2, organizer).getId();
        var oldest = new UUID(0, 1);
        jdbc.update("""
                INSERT INTO solo_roster_operations_db
                    (tournament_id, request_id, actor_id, action, request_hash, result, before_state, after_state, created_at)
                SELECT ?, lpad(to_hex(i), 32, '0')::uuid, ?, 'ADD', 'original', 'result', '[]', '[]',
                       timestamp '2025-01-01' + i * interval '1 minute'
                FROM generate_series(1, 101) AS seq(i)
                """, first, organizer.getId());
        assertThat(operations.find(second, oldest)).isEmpty();
        operations.save(new SoloRosterOperations.NewOperation(second, oldest, organizer.getId(), Action.REMOVE,
                "second", "other result", "before", "after"));

        var history = operations.history(first);
        assertThat(history).hasSize(100);
        assertThat(history).extracting(SoloRosterOperations.History::at).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(history.get(0).requestId()).isEqualTo(new UUID(0, 101));
        assertThat(history.get(99).requestId()).isEqualTo(new UUID(0, 2));
        assertThat(operations.find(first, oldest)).contains(new SoloRosterOperations.Saved("original", "result"));
        assertThat(operations.find(second, oldest)).contains(new SoloRosterOperations.Saved("second", "other result"));
        assertThat(operations.history(second)).singleElement().satisfies(entry -> {
            assertThat(entry.requestId()).isEqualTo(oldest);
            assertThat(entry.action()).isEqualTo("REMOVE");
            assertThat(entry.actorId()).isEqualTo(organizer.getId());
            assertThat(entry.before()).isEqualTo("before");
            assertThat(entry.after()).isEqualTo("after");
        });
    }

    @Test void paymentsPresenceIdentityAndAuditSurviveMergeAndReplay() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);var b=single(e,RegistrationStatus.SOLO_ADD_LATER);
        a.setAttended(true); registrations.saveAndFlush(a);
        var pa=paid(a,"ARS");var pb=paid(b,"USD");var originalA=a.getId();var originalB=b.getId();
        var c=checked(e,o,pairing(a,b));var result=service.apply(e.getId(),o,c);
        assertThat(service.apply(e.getId(),o,c)).isEqualTo(result);
        entities.flush();entities.clear();
        a=registrations.findById(originalA).orElseThrow();b=registrations.findById(originalB).orElseThrow();
        assertThat(a.getPartner().getId()).isEqualTo(b.getPlayer().getId());
        assertThat(b.getPartner().getId()).isEqualTo(a.getPlayer().getId());
        assertThat(a.getPairBookingId()).isEqualTo(b.getPairBookingId());
        assertThat(a.getAttended()).isTrue();assertThat(b.getAttended()).isFalse();
        assertThat(registrations.findByTournamentId(e.getId())).hasSize(2);
        assertThat(registrations.countConfirmedPairs(e.getId())).isEqualTo(1);
        assertThat(payments.findByTournamentId(e.getId())).extracting(Payment::getId).containsExactlyInAnyOrder(pa.getId(),pb.getId());
        var data=paymentService.getPaymentManagementData(e.getId());
        assertThat(data).hasSize(2);assertThat(data).extracting(d->d.getCurrency()).containsExactlyInAnyOrder("ARS","USD");
        assertThat(data).allSatisfy(d->{assertThat(d.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);assertThat(d.getAmount()).isEqualByComparingTo("1250.50");});
        assertThat(service.board(e.getId(),o).singles()).isEmpty();
        assertThat(service.board(e.getId(),o).history()).singleElement().satisfies(h->{assertThat(h.actorId()).isEqualTo(o.getId());assertThat(h.before()).contains(originalA.toString(),originalB.toString());});
        verify(email,never()).sendRegistrationCancelledEmail(any(),any(),any(),any(),any(),any(),any(),any());
    }

    @Test void reservePairDoesNotJumpEarlierCompletePairAndBothPaymentsRemain() {
        var o=admin();var e=event(1,o);
        var occupiedA=single(e,RegistrationStatus.CONFIRMED);var occupiedB=single(e,RegistrationStatus.SOLO_SEARCH);
        apply(e,o,pairing(occupiedA,occupiedB));
        var earlyA=single(e,RegistrationStatus.SOLO_SEARCH);var earlyB=single(e,RegistrationStatus.SOLO_ADD_LATER);
        earlyA.setQueuedAt(LocalDateTime.now().minusDays(2));registrations.saveAndFlush(earlyA);
        apply(e,o,pairing(earlyA,earlyB));
        var lateA=single(e,RegistrationStatus.SOLO_SEARCH);var lateB=single(e,RegistrationStatus.SOLO_SEARCH);
        paid(lateA,"ARS");paid(lateB,"ARS");
        assertThat(apply(e,o,pairing(lateA,lateB)).status()).isEqualTo("WAITLIST");
        assertThat(registrations.countConfirmedPairs(e.getId())).isEqualTo(1);
        occupiedA.setPartner(null);occupiedA.setPartnerFirstName(null);occupiedA.setPartnerLastName(null);
        occupiedB.setIsActive(false);occupiedB.setStatus(RegistrationStatus.CANCELLED);registrations.saveAllAndFlush(List.of(occupiedA,occupiedB));
        apply(e,o,new Command(UUID.randomUUID(),Action.REMOVE,occupiedA.getId(),null,null,null,false,null));
        assertThat(earlyA.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(lateA.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(registrations.countConfirmedPairs(e.getId())).isEqualTo(1);
        assertThat(payments.findByTournamentId(e.getId())).hasSize(2);
    }

    @Test void mergingTwoRetainedPlacesReleasesOnePlaceAndPromotesReserveOnce() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.CONFIRMED);var b=single(e,RegistrationStatus.CONFIRMED);
        var reserveA=single(e,RegistrationStatus.SOLO_SEARCH);var reserveB=single(e,RegistrationStatus.SOLO_ADD_LATER);
        assertThat(apply(e,o,pairing(reserveA,reserveB)).status()).isEqualTo("WAITLIST");
        var c=checked(e,o,pairing(a,b));
        assertThat(service.apply(e.getId(),o,c).status()).isEqualTo("CONFIRMED");
        service.apply(e.getId(),o,c);
        assertThat(reserveA.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(registrations.countConfirmedPairs(e.getId())).isEqualTo(2);
        assertThat(registrations.findByTournamentId(e.getId())).hasSize(4);
    }

    @Test void retainedPlacePlusReserveKeepsMainAndIndividualAttendance() {
        var o=admin();var e=event(1,o);var main=single(e,RegistrationStatus.CONFIRMED);var reserve=single(e,RegistrationStatus.SOLO_SEARCH);
        main.setAttended(true);registrations.saveAndFlush(main);paid(main,"ARS");
        assertThat(apply(e,o,pairing(reserve,main)).status()).isEqualTo("CONFIRMED");
        assertThat(reserve.getMainPlayerId()).isEqualTo(main.getPlayer().getId());
        assertThat(registrations.countConfirmedPairs(e.getId())).isEqualTo(1);
        assertThat(reserve.getAttended()).isFalse();
        assertThat(paymentService.getPaymentManagementData(e.getId())).filteredOn(d->d.getPlayerId().equals(reserve.getPlayer().getId()))
                .singleElement().satisfies(d->assertThat(d.getPaymentStatus()).isNotEqualTo(PaymentStatus.PAID));
    }

    @Test void guestHasNoEmailRequirementAndRetryDoesNotCreateAnotherProfile() {
        var o=admin();var e=event(2,o);long before=players.count();
        var guest=new PlayerInput(null,"Учебный","Гость","+5491176543210",null);
        var c=checked(e,o,new Command(UUID.randomUUID(),Action.ADD,null,null,guest,Kind.ADD_LATER,false,null));
        var r=service.apply(e.getId(),o,c);service.apply(e.getId(),o,c);
        assertThat(players.count()).isEqualTo(before+1);
        var row=registrations.findById(r.registrationId()).orElseThrow();assertThat(row.getPlayer().isGuestAccount()).isTrue();
        var again=apply(e,o,new Command(UUID.randomUUID(),Action.ADD,null,null,new PlayerInput(row.getPlayer().getId(),null,null,null,null),Kind.SEARCH,false,null));
        assertThat(again.existing()).isTrue();assertThat(again.registrationId()).isEqualTo(row.getId());
        assertThat(registrations.findByTournamentId(e.getId())).hasSize(1);
    }

    @Test void multipleGuestsWithoutTelegramCanBeAddedIndependently() {
        var o=admin();var e=event(2,o);
        for(int i=1;i<=2;i++) {
            var guest=new PlayerInput(null,"Гость","Без Telegram "+i,"+549117654322"+i,i==1?null:"");
            var result=apply(e,o,new Command(UUID.randomUUID(),Action.ADD,null,null,guest,Kind.ADD_LATER,false,null));
            assertThat(registrations.findById(result.registrationId()).orElseThrow().getPlayer().getTelegramUsername()).isNull();
        }
        assertThat(registrations.findByTournamentId(e.getId())).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({
            "+12025550171,+12025550171",
            "+12025550171,+1 (202) 555-0171",
            "+5491176543210,011 15-7654-3210",
            "+79123456789,+7 (912) 345-67-89"
    })
    void guestPhonePreviewAndApplyPreserveEveryExistingProfileField(String storedPhone, String enteredPhone) {
        var owner = admin();
        var event = event(2, owner);
        var existing = player();
        existing.setTelefono(storedPhone);
        existing.setTelegramUsername("original_guest");
        existing.setPlayingSide(PlayingSide.RIGHT);
        players.saveAndFlush(existing);
        var history = single(event(2, owner), RegistrationStatus.SOLO_SEARCH);
        history.setPlayer(existing);
        registrations.saveAndFlush(history);
        var payment = paid(history, "USD");
        String before = profileSnapshot(existing.getId());
        long count = players.count();
        var input = new PlayerInput(null, "Другое", "Имя", enteredPhone, "@incoming_guest", PlayingSide.LEFT);
        var command = new Command(UUID.randomUUID(), Action.ADD, null, null, input, Kind.SEARCH, false, null);

        assertThat(service.preview(event.getId(), owner, command).participants()).singleElement().satisfies(person -> {
            assertThat(person.playerId()).isEqualTo(existing.getId());
            assertThat(person.name()).isEqualTo(existing.getNombreCompleto());
            assertThat(person.playingSide()).isEqualTo(PlayingSide.RIGHT);
        });
        var checked = checked(event, owner, command);
        var result = service.apply(event.getId(), owner, checked);
        assertThat(service.apply(event.getId(), owner, checked)).isEqualTo(result);
        assertThat(apply(event, owner, commandWithNewRequest(command)).existing()).isTrue();
        entities.flush();
        entities.clear();

        assertThat(profileSnapshot(existing.getId())).isEqualTo(before);
        assertThat(players.count()).isEqualTo(count);
        assertThat(registrations.findByTournamentId(event.getId())).singleElement()
                .satisfies(row -> assertThat(row.getPlayer().getId()).isEqualTo(existing.getId()));
        assertThat(payments.findById(payment.getId()).orElseThrow().getRegistration().getId()).isEqualTo(history.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void addingExistingPlayerAsGuestDoesNotFillAnUnknownSide(boolean guestAccount) {
        var owner = admin();
        var event = event(2, owner);
        var existing = player();
        existing.setTelefono("+12025550172");
        if (guestAccount) existing.setEmail("guest." + UUID.randomUUID() + "@1padel.guest");
        players.saveAndFlush(existing);
        String before = profileSnapshot(existing.getId());
        var input = new PlayerInput(null, "Новый", "Гость", existing.getTelefono(), "new_telegram", PlayingSide.LEFT);

        apply(event, owner, new Command(UUID.randomUUID(), Action.ADD, null, null, input, Kind.ADD_LATER, false, null));
        entities.flush();
        entities.clear();
        assertThat(profileSnapshot(existing.getId())).isEqualTo(before);
    }

    @Test void aNewGuestReceivesSideAndTelegramOnlyAtCreation() {
        var owner = admin();
        var event = event(2, owner);
        var input = new PlayerInput(null, "Новый", "Гость", "+12025550173", "@created_guest", PlayingSide.EITHER);
        var result = apply(event, owner, new Command(UUID.randomUUID(), Action.ADD, null, null, input, Kind.SEARCH, false, null));
        entities.clear();
        var created = registrations.findById(result.registrationId()).orElseThrow().getPlayer();
        assertThat(created.isGuestAccount()).isTrue();
        assertThat(created.getPlayingSide()).isEqualTo(PlayingSide.EITHER);
        assertThat(created.getTelegramUsername()).isEqualTo("created_guest");
        String before = profileSnapshot(created.getId());
        var changed = new PlayerInput(null, "Другое", "Имя", "+1 (202) 555-0173", null, null);
        assertThat(apply(event, owner, new Command(UUID.randomUUID(), Action.ADD, null, null, changed, Kind.SEARCH, false, null)).existing()).isTrue();
        entities.flush();
        assertThat(profileSnapshot(created.getId())).isEqualTo(before);
    }

    @Test void guestPartnerUsesTheSameExistingProfileWithoutOverwritingSide() {
        var owner = admin();
        var event = event(2, owner);
        var source = single(event, RegistrationStatus.SOLO_SEARCH);
        var existing = player();
        existing.setTelefono("+12025550174");
        existing.setPlayingSide(PlayingSide.RIGHT);
        players.saveAndFlush(existing);
        String before = profileSnapshot(existing.getId());
        var input = new PlayerInput(null, "Чужое", "Имя", "+1 (202) 555-0174", "new_partner", PlayingSide.LEFT);
        var result = apply(event, owner, new Command(UUID.randomUUID(), Action.PAIR, source.getId(), null, input, null, false, null));
        entities.flush();
        entities.clear();
        assertThat(registrations.findById(result.registrationId()).orElseThrow().getPartner().getId()).isEqualTo(existing.getId());
        assertThat(profileSnapshot(existing.getId())).isEqualTo(before);
    }

    @Test void conflictingAndAmbiguousGuestContactsAreRejectedBeforeWriting() {
        var owner = admin();
        var event = event(2, owner);
        var first = player();
        first.setTelefono("+12025550175");
        players.saveAndFlush(first);
        var second = player();
        second.setTelefono("+1 (202) 555-0175");
        second.setTelegramUsername("another_profile");
        players.saveAndFlush(second);
        long count = players.count();
        var input = new PlayerInput(null, "Новый", "Гость", first.getTelefono(), null, PlayingSide.LEFT);
        assertThatThrownBy(() -> service.preview(event.getId(), owner,
                new Command(UUID.randomUUID(), Action.ADD, null, null, input, Kind.SEARCH, false, null)))
                .hasMessage("solo.error.contact");
        second.setTelefono("+12025550176");
        players.saveAndFlush(second);
        var conflict = new PlayerInput(null, "Новый", "Гость", first.getTelefono(), "another_profile", PlayingSide.LEFT);
        assertThatThrownBy(() -> service.preview(event.getId(), owner,
                new Command(UUID.randomUUID(), Action.ADD, null, null, conflict, Kind.SEARCH, false, null)))
                .hasMessage("solo.error.contact");
        assertThat(players.count()).isEqualTo(count);
        assertThat(registrations.findByTournamentId(event.getId())).isEmpty();
    }

    @Test void aProfileCreatedAfterGuestPreviewRequiresARecheckWithoutOverwritingIt() {
        var owner = admin();
        var event = event(2, owner);
        var input = new PlayerInput(null, "Новый", "Гость", "+12025550177", null, PlayingSide.LEFT);
        var command = checked(event, owner, new Command(UUID.randomUUID(), Action.ADD, null, null, input, Kind.SEARCH, false, null));
        var existing = player();
        existing.setTelefono(input.phone());
        existing.setPlayingSide(PlayingSide.RIGHT);
        players.saveAndFlush(existing);
        String before = profileSnapshot(existing.getId());
        assertThatThrownBy(() -> service.apply(event.getId(), owner, command)).hasMessage("solo.error.stale");
        entities.flush();
        assertThat(profileSnapshot(existing.getId())).isEqualTo(before);
        assertThat(registrations.findByTournamentId(event.getId())).isEmpty();
    }

    private String profileSnapshot(Long id) {
        return jdbc.queryForObject("SELECT to_jsonb(p)::text FROM player_padel_db p WHERE id=?", String.class, id);
    }

    private Command commandWithNewRequest(Command command) {
        return new Command(UUID.randomUUID(), command.action(), command.registrationId(), command.partnerRegistrationId(),
                command.player(), command.kind(), command.overrideLevel(), null);
    }

    @Test void removalKeepsPaymentsProfileAndHistoryAndRestoringDoesNotReuseOldPayment() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);var p=paid(a,"USD");
        apply(e,o,new Command(UUID.randomUUID(),Action.REMOVE,a.getId(),null,null,null,false,null));
        assertThat(a.getIsActive()).isFalse();assertThat(players.existsById(a.getPlayer().getId())).isTrue();
        assertThat(payments.findById(p.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(service.board(e.getId(),o).cancelled()).singleElement().satisfies(x->assertThat(x.payments()).hasSize(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM registration_cancellation_members WHERE registration_id=?",Long.class,a.getId())).isEqualTo(1);
        var restored=apply(e,o,new Command(UUID.randomUUID(),Action.ADD,null,null,new PlayerInput(a.getPlayer().getId(),null,null,null,null),Kind.SEARCH,false,null));
        assertThat(restored.registrationId()).isEqualTo(a.getId());
        assertThat(service.board(e.getId(),o).singles()).singleElement().satisfies(x->assertThat(x.payments()).isEmpty());
        assertThat(payments.findByTournamentId(e.getId())).hasSize(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void journalInsertFailureRollsBackRemovalAndSuppressesNotification() {
        record RemovalFixture(Owner owner, long tournamentId, long clubId, long playerId,
                              long registrationId, long teamId, long paymentId) {}

        var tx = new TransactionTemplate(transactionManager);
        var fixture = Objects.requireNonNull(tx.execute(status -> {
            var organizer = admin();
            var tournament = event(2, organizer);
            var row = single(tournament, RegistrationStatus.CONFIRMED);
            var team = teams.saveAndFlush(AmericanoTeam.builder().tournament(tournament).teamNumber(1)
                    .player1(row.getPlayer()).currentPosition(0).build());
            var payment = paid(row, "ARS");
            return new RemovalFixture(organizer, tournament.getId(), tournament.getClubId(), row.getPlayer().getId(),
                    row.getId(), team.getId(), payment.getId());
        }));

        try {
            var requestId = UUID.randomUUID();
            var command = new Command(requestId, Action.REMOVE, fixture.registrationId(), null, null, null, false, null);
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("""
                        ALTER TABLE solo_roster_operations_db ADD CONSTRAINT test_solo_roster_journal_failure
                        CHECK (tournament_id <> %d OR request_id <> '%s'::uuid) NOT VALID
                        """.formatted(fixture.tournamentId(), requestId));
                apply(events.findById(fixture.tournamentId()).orElseThrow(), fixture.owner(), command);
            })).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("test_solo_roster_journal_failure");

            tx.executeWithoutResult(status -> {
                var row = registrations.findById(fixture.registrationId()).orElseThrow();
                assertThat(row.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
                assertThat(row.getIsActive()).isTrue();
                assertThat(row.getPosition()).isEqualTo(1);
                assertThat(row.getCancellationVersion()).isZero();
                assertThat(teams.findByTournamentId(fixture.tournamentId())).extracting(AmericanoTeam::getId)
                        .containsExactly(fixture.teamId());
                assertThat(payments.findById(fixture.paymentId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PAID);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM registration_cancellations WHERE tournament_id = ?",
                        Long.class, fixture.tournamentId())).isZero();
                assertThat(operations.history(fixture.tournamentId())).isEmpty();
            });
            verifyNoInteractions(email);
        } finally {
            tx.executeWithoutResult(status -> deleteCommittedFixture(fixture.tournamentId(), fixture.owner().getId(),
                    fixture.clubId(), List.of(fixture.playerId())));
        }
    }

    @Test void stalePreviewAndChangedIdempotencyPayloadAreRejectedWithoutPartialWrites() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);var b=single(e,RegistrationStatus.SOLO_SEARCH);
        var c=checked(e,o,pairing(a,b));paid(a,"ARS");
        assertThatThrownBy(()->service.apply(e.getId(),o,c)).isInstanceOf(SoloRosterException.class).hasMessage("solo.error.stale");
        assertThat(a.getPartner()).isNull();
        var fresh=checked(e,o,c);service.apply(e.getId(),o,fresh);
        var conflict=new Command(c.requestId(),Action.REMOVE,a.getId(),null,null,null,false,null);
        assertThatThrownBy(()->service.apply(e.getId(),o,conflict)).hasMessage("solo.error.request");
    }

    @Test void changingEventRequirementsInvalidatesAnEarlierPreview() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);var b=single(e,RegistrationStatus.SOLO_SEARCH);
        var c=checked(e,o,pairing(a,b));e.setCategoriaNivel(Nivel.C7);events.saveAndFlush(e);
        assertThatThrownBy(()->service.apply(e.getId(),o,c)).hasMessage("solo.error.stale");
        assertThat(a.getPartner()).isNull();
    }

    @ParameterizedTest @EnumSource(value=OwnerRole.class,names={"SUPER_ADMIN","ADMIN","ORGANIZER","CLUB_ADMIN"})
    void everyExistingManagementRoleUsesOrdinaryPageAndApi(OwnerRole role) throws Exception {
        var o=owner(role);var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);
        mvc.perform(get("/admin/tournaments/"+e.getId()+"/participants").with(user(o)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.singles[0].registrationId").value(a.getId()));
        mvc.perform(get("/admin/tournaments/"+e.getId()+"/payments").with(user(o)))
                .andExpect(status().isOk()).andExpect(view().name("admin/tournaments/payments"));
    }

    @Test void ownershipCsrfPlayerRoleAndForeignRegistrationAreEnforcedAtApi() throws Exception {
        var o=owner(OwnerRole.CLUB_ADMIN);var e=event(2,o);var other=owner(OwnerRole.CLUB_ADMIN);other.setClubId(e.getClubId());owners.saveAndFlush(other);
        var a=single(e,RegistrationStatus.SOLO_SEARCH);String url="/admin/tournaments/"+e.getId()+"/participants";
        mvc.perform(get(url).with(user(other))).andExpect(status().isForbidden());
        mvc.perform(get(url).with(playerUser(a.getPlayer()))).andExpect(redirectedUrl("/error/403"));
        var command=new Command(UUID.randomUUID(),Action.REMOVE,a.getId(),null,null,null,false,null);
        mvc.perform(post(url).with(user(o)).contentType("application/json").content(json.writeValueAsString(command))).andExpect(redirectedUrl("/error/403"));
        mvc.perform(post(url).with(user(other)).with(csrf()).contentType("application/json").content(json.writeValueAsString(command))).andExpect(status().isForbidden());
        var foreign=single(event(2,other),RegistrationStatus.SOLO_SEARCH);
        var invalid=new Command(UUID.randomUUID(),Action.PAIR,a.getId(),foreign.getId(),null,null,false,null);
        mvc.perform(post(url+"/preview").with(user(o)).with(csrf()).contentType("application/json").content(json.writeValueAsString(invalid)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("solo.error.single"));
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentEmployeesAndConcurrentRetryCannotCreateDuplicatePairs(boolean retry) throws Exception {
        var tx = new TransactionTemplate(transactionManager);
        var ids = tx.execute(status -> {
            var o = admin(); var e = event(1,o);
            var a = single(e,RegistrationStatus.SOLO_SEARCH);var b = single(e,RegistrationStatus.SOLO_ADD_LATER);
            paid(a,"ARS");paid(b,"USD");
            return new long[]{o.getId(),e.getId(),a.getId(),b.getId(),a.getPlayer().getId(),b.getPlayer().getId(),e.getClubId()};
        });
        var command = new Command(UUID.randomUUID(),Action.PAIR,ids[2],ids[3],null,null,false,null);
        var checked = tx.execute(status -> checked(events.findById(ids[1]).orElseThrow(),owners.findById(ids[0]).orElseThrow(),command));
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Result> call = () -> {start.await();return tx.execute(status -> service.apply(ids[1],owners.findById(ids[0]).orElseThrow(),checked));};
            Callable<Result> other = retry ? call : () -> {
                start.await();
                var distinct = new Command(UUID.randomUUID(),checked.action(),checked.registrationId(),checked.partnerRegistrationId(),
                        null,null,false,checked.expectedState());
                return tx.execute(status -> service.apply(ids[1],owners.findById(ids[0]).orElseThrow(),distinct));
            };
            var first = executor.submit(call);var second = executor.submit(other);start.countDown();
            if(retry) assertThat(first.get(30,TimeUnit.SECONDS)).isEqualTo(second.get(30,TimeUnit.SECONDS));
            else {
                int successes=0;
                for(var future:List.of(first,second)) {
                    try {future.get(30,TimeUnit.SECONDS);successes++;}
                    catch(ExecutionException error) {assertThat(error.getCause()).isInstanceOf(SoloRosterException.class);}
                }
                assertThat(successes).isEqualTo(1);
            }
            tx.executeWithoutResult(status -> {
                assertThat(registrations.findByTournamentId(ids[1])).hasSize(2);
                assertThat(registrations.countConfirmedPairs(ids[1])).isEqualTo(1);
                assertThat(payments.findByTournamentId(ids[1])).hasSize(2);
                assertThat(service.board(ids[1],owners.findById(ids[0]).orElseThrow()).history()).hasSize(1);
            });
        } finally {
            executor.shutdownNow();
            tx.executeWithoutResult(status -> deleteCommittedFixture(ids[1], ids[0], ids[6], List.of(ids[4], ids[5])));
        }
    }

    private void deleteCommittedFixture(long tournamentId, long ownerId, long clubId, List<Long> playerIds) {
        var tournament = events.findById(tournamentId).orElseThrow();
        tournament.setIsActive(false);
        events.saveAndFlush(tournament);
        jdbc.update("""
                DELETE FROM marketing_payment_progress_db WHERE payment_id IN (
                    SELECT p.id FROM payments_db p JOIN tournament_registrations_db r ON p.registration_id = r.id
                    WHERE r.tournament_id = ?)
                """, tournamentId);
        jdbc.update("""
                DELETE FROM marketing_paid_slots_db WHERE registration_id IN (
                    SELECT id FROM tournament_registrations_db WHERE tournament_id = ?)
                """, tournamentId);
        jdbc.update("""
                DELETE FROM marketing_registrations_db WHERE registration_id IN (
                    SELECT id FROM tournament_registrations_db WHERE tournament_id = ?)
                """, tournamentId);
        tournamentService.deleteTournament(tournamentId);
        players.deleteAllById(playerIds);
        owners.deleteById(ownerId);
        clubs.deleteById(clubId);
    }

    @Test void oldTextGuestHasIndependentAttendanceAndPaymentAfterReload() {
        var o=admin();var e=event(1,o);var a=single(e,RegistrationStatus.CONFIRMED);
        a.setPartnerFirstName("Гость");a.setPartnerLastName("Текстовый");a.setAttended(true);
        registrations.saveAndFlush(a);paid(a,"ARS");
        var guest=new PaymentUpdateDto();guest.setRegistrationId(a.getId());guest.setPartnerRow(true);
        guest.setAttended(false);guest.setAmount(new BigDecimal("25"));guest.setCurrency("USD");
        guest.setPaymentMethod(PaymentMethod.CASH);guest.setPaymentStatus(PaymentStatus.PAID);
        paymentService.savePaymentManagementData(e.getId(),List.of(guest),o.getId());
        entities.flush();entities.clear();
        var data=paymentService.getPaymentManagementData(e.getId());
        assertThat(data).hasSize(2);
        assertThat(data).filteredOn(d->d.isPartnerRow()).singleElement().satisfies(d->{assertThat(d.getAttended()).isFalse();assertThat(d.getCurrency()).isEqualTo("USD");});
        assertThat(data).filteredOn(d->!d.isPartnerRow()).singleElement().satisfies(d->assertThat(d.getAttended()).isTrue());
        guest.setAttended(true);paymentService.savePaymentManagementData(e.getId(),List.of(guest),o.getId());
        entities.flush();entities.clear();
        assertThat(paymentService.getPaymentManagementData(e.getId())).filteredOn(d->d.isPartnerRow())
                .singleElement().satisfies(d->assertThat(d.getAttended()).isTrue());
        assertThat(payments.findByTournamentId(e.getId())).hasSize(2);
    }

    @Test void levelWarningRequiresExplicitManualAdmissionAndProfilesStayUnchanged() {
        var o=admin();var e=event(1,o);e.setCategoriaNivel(Nivel.C7);events.saveAndFlush(e);
        var a=single(e,RegistrationStatus.SOLO_SEARCH);var b=single(e,RegistrationStatus.SOLO_SEARCH);
        b.getPlayer().setNivelJugador(Nivel.SIN_ESPECIFICAR);players.saveAndFlush(b.getPlayer());
        var c=checked(e,o,pairing(a,b));
        assertThat(service.preview(e.getId(),o,c).levelOverrideRequired()).isTrue();
        assertThatThrownBy(()->service.apply(e.getId(),o,c)).hasMessage("solo.error.level");
        var accepted=new Command(c.requestId(),c.action(),c.registrationId(),c.partnerRegistrationId(),c.player(),c.kind(),true,c.expectedState());
        service.apply(e.getId(),o,accepted);
        assertThat(b.getPlayer().getNivelJugador()).isEqualTo(Nivel.SIN_ESPECIFICAR);
    }

    @Test void previouslySavedBracketMatchAlsoProtectsRegistrationComposition() {
        var o=admin();var e=event(2,o);var a=single(e,RegistrationStatus.SOLO_SEARCH);var b=single(e,RegistrationStatus.SOLO_SEARCH);
        brackets.saveAndFlush(Match.builder().tournamentId(e.getId()).ronda(1).partidoNumero(1)
                .tipo(MatchType.PAREJAS).player1Id(a.getPlayer().getId()).player2Id(b.getPlayer().getId()).build());
        assertThatThrownBy(()->service.preview(e.getId(),o,pairing(a,b))).hasMessage("solo.error.matches");
        assertThat(a.getPartner()).isNull();
    }

    @Test
    void bracketGuardUsesAllFourPlayerSlotsAndDistinguishesAnUnrelatedMatchFromAnEmptyBracket() {
        var owner = admin();
        var tournament = event(4, owner);
        var emptyTournament = event(4, owner);
        var first = player().getId();
        var second = player().getId();
        var third = player().getId();
        var fourth = player().getId();
        var match = brackets.saveAndFlush(Match.builder().tournamentId(tournament.getId())
                .ronda(1).partidoNumero(1).tipo(MatchType.PAREJAS)
                .player1Id(first).player2Id(second).player3Id(third).player4Id(fourth).build());
        for (var participant : List.of(first, second, third, fourth)) {
            assertThatExceptionOfType(SoloRosterException.class)
                    .isThrownBy(() -> rosterTeams.guard(tournament.getId(), List.of(participant)))
                    .withMessage("solo.error.matches")
                    .satisfies(error -> assertThat(error.arguments()).containsExactly("#" + match.getId()));
        }
        assertThatExceptionOfType(SoloRosterException.class)
                .isThrownBy(() -> rosterTeams.guard(tournament.getId(), List.of())).withMessage("solo.error.stage");
        assertThatCode(() -> rosterTeams.guard(emptyTournament.getId(), List.of(third))).doesNotThrowAnyException();
    }

    @Test void unplayedImportedTeamIsCompletedWithoutDuplicateAndPlayedTeamIsProtected() {
        var o=admin();var e=event(4,o);var a=single(e,RegistrationStatus.CONFIRMED);var b=single(e,RegistrationStatus.SOLO_SEARCH);
        assertThat(conduct.importFromRegistrations(e.getId())).isZero();
        var incomplete=teams.saveAndFlush(AmericanoTeam.builder().tournament(e).teamNumber(1).player1(a.getPlayer()).currentPosition(0).attended(true).build());
        a.setAttended(true);b.setAttended(true);registrations.saveAllAndFlush(List.of(a,b));
        apply(e,o,pairing(a,b));assertThat(teams.findByTournamentId(e.getId())).singleElement().satisfies(t->{assertThat(t.getId()).isEqualTo(incomplete.getId());assertThat(t.getPlayer2()).isNotNull();assertThat(t.getAttended()).isTrue();});
        assertThat(conduct.importFromRegistrations(e.getId())).isZero();
        var c=single(e,RegistrationStatus.CONFIRMED);var d=single(e,RegistrationStatus.SOLO_SEARCH);
        var ct=teams.saveAndFlush(AmericanoTeam.builder().tournament(e).teamNumber(2).player1(c.getPlayer()).currentPosition(0).build());
        var round=rounds.saveAndFlush(AmericanoRound.builder().tournament(e).roundNumber(1).pointsPerMatch(6).isDoubles(true).courts(2).phase(TournamentPhase.QUALIFICATION).build());
        var match=matches.saveAndFlush(AmericanoMatch.builder().tournament(e).round(round).matchNumber(1).isDoubles(true).team1Id(ct.getId()).team2Id(incomplete.getId()).team1Player1(c.getPlayer()).team2Player1(a.getPlayer()).build());
        assertThatThrownBy(()->service.preview(e.getId(),o,pairing(c,d))).hasMessage("solo.error.matches");
        assertThat(matches.findById(match.getId()).orElseThrow().getTeam1Id()).isEqualTo(ct.getId());
        assertThat(c.getPartner()).isNull();
    }

    private Command change(Action action, TournamentRegistration first, TournamentRegistration second, PlayerPadel next) {
        var input = next == null ? null : new PlayerInput(next.getId(), null, null, null, null);
        return new Command(UUID.randomUUID(), action, first.getId(), second.getId(), input, null, false, null);
    }

    @Test
    void ownerReplacesBookerWithExistingSingleWithoutMovingOtherPaymentsOrCreatingAnotherPlace() {
        var owner = admin();
        var event = event(1, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        var c = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var booking = a.getPairBookingId();
        a.setPairBookedBy(b.getPlayer().getId());
        b.setPairBookedBy(b.getPlayer().getId());
        a.setAttended(true);
        b.setAttended(true);
        registrations.saveAllAndFlush(List.of(a, b));
        var original = paid(b, "USD");
        var incoming = paid(c, "ARS");
        var command = checked(event, owner, change(Action.REPLACE, b, a, c.getPlayer()));
        var result = service.apply(event.getId(), owner, command);
        assertThat(service.apply(event.getId(), owner, command)).isEqualTo(result);
        assertThat(a.getPartner().getId()).isEqualTo(c.getPlayer().getId());
        assertThat(a.getAttended()).isTrue();
        assertThat(b.getIsActive()).isFalse();
        assertThat(c.getAttended()).isFalse();
        assertThat(c.getPairBookingId()).isEqualTo(booking);
        assertThat(c.getPairBookedBy()).isEqualTo(b.getPlayer().getId());
        assertThat(original.getRegistration().getId()).isEqualTo(b.getId());
        assertThat(incoming.getRegistration().getId()).isEqualTo(c.getId());
        assertThat(incoming.getPairBookingId()).isEqualTo(booking);
        assertThat(registrations.countConfirmedPairs(event.getId())).isOne();
        assertThat(service.board(event.getId(), owner).departures()).singleElement().satisfies(entry -> {
            assertThat(entry.actor()).isEqualTo("OWNER");
            assertThat(entry.actorId()).isEqualTo(owner.getId());
            assertThat(entry.reason()).isEqualTo("PARTICIPANT_REPLACED");
            assertThat(entry.payments()).extracting(Money::id).containsExactly(original.getId());
        });
        assertThatThrownBy(() -> checked(event, owner, change(Action.REPLACE, c, a, b.getPlayer())))
                .hasMessage("pair.roster.review");
        assertThat(original.getRegistration().getId()).isEqualTo(b.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void partialWithdrawalAndSplitRetainOnlyOnePlace(boolean split) {
        var owner = admin();
        var event = event(1, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var payment = paid(b, "ARS");
        var c = single(event, RegistrationStatus.SOLO_SEARCH);
        var d = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(c, d));
        var command = split ? change(Action.SPLIT, a, b, null) : change(Action.REPORTED_EXIT, b, a, null);
        apply(event, owner, command);
        assertThat(a.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(a.getPartner()).isNull();
        assertThat(c.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(b.getIsActive()).isEqualTo(split);
        assertThat(b.getStatus()).isEqualTo(split ? RegistrationStatus.WAITLIST : RegistrationStatus.CANCELLED);
        assertThat(payment.getRegistration().getId()).isEqualTo(b.getId());
        assertThat(payment.getPairBookingId()).isEqualTo(b.getPairBookingId());
        var board = service.board(event.getId(), owner);
        assertThat(board.departures()).hasSize(split ? 0 : 1);
        assertThat(board.singles()).hasSize(split ? 2 : 1);
        if (split) {
            assertThat(a.getPairBookingId()).isNotEqualTo(b.getPairBookingId());
            verify(email, never()).sendRegistrationCancelledEmail(any(), any(), any(), any(), any(), any(), any(), any());
        } else {
            assertThat(board.departures().get(0).reason()).isEqualTo("PARTICIPANT_WITHDRAWAL");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void fullCancellationUsesAcceptedQuoteOnceAndPromotesOnlyReadyPair(boolean late) {
        var owner = admin();
        var event = event(1, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var c = single(event, RegistrationStatus.SOLO_SEARCH);
        var d = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(c, d));
        acceptTerms(a, b, late);
        var money = paid(a, "ARS");
        var command = checked(event, owner, change(Action.CANCEL_PAIR, a, b, null));
        var quote = service.preview(event.getId(), owner, command).impact().settlement();
        assertThat(quote.late()).isEqualTo(late);
        assertThat(quote.refundable()).isEqualByComparingTo(late ? "250.50" : "1250.50");
        var result = service.apply(event.getId(), owner, command);
        assertThat(service.apply(event.getId(), owner, command)).isEqualTo(result);
        assertThat(a.getIsActive()).isFalse();
        assertThat(b.getIsActive()).isFalse();
        assertThat(c.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(d.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(money.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(jdbc.queryForObject("SELECT refundable FROM pair_cancellations_db WHERE booking_id=?",
                BigDecimal.class, a.getPairBookingId())).isEqualByComparingTo(quote.refundable());
        assertThat(service.board(event.getId(), owner).departures()).hasSize(2);
    }

    @Test
    void startedEventAllowsReplacementInPlaceButBlocksConcurrentAssignmentAndAnotherPair() {
        var owner = admin();
        var event = event(3, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var imported = teams.saveAndFlush(AmericanoTeam.builder().tournament(event).teamNumber(1)
                .player1(b.getPlayer()).player2(a.getPlayer()).currentPosition(0).build());
        event.setFechaInicio(LocalDate.now().minusDays(1));
        events.saveAndFlush(event);
        var newcomer = player();
        var command = change(Action.REPLACE, b, a, newcomer);
        assertThat(service.preview(event.getId(), owner, command).impact().afterStart()).isTrue();
        var result = apply(event, owner, command);
        assertThat(teams.findByTournamentId(event.getId())).singleElement().satisfies(team -> {
            assertThat(team.getId()).isEqualTo(imported.getId());
            assertThat(team.getPlayer2().getId()).isEqualTo(newcomer.getId());
        });
        var next = registrations.findById(result.partnerRegistrationId()).orElseThrow();
        var pending = checked(event, owner, change(Action.REPLACE, next, a, player()));
        brackets.saveAndFlush(Match.builder().tournamentId(event.getId()).ronda(1).partidoNumero(1)
                .tipo(MatchType.PAREJAS).player1Id(a.getPlayer().getId()).player2Id(newcomer.getId()).build());
        assertThatThrownBy(() -> service.apply(event.getId(), owner, pending)).hasMessage("solo.error.matches");
        assertThat(a.getPartner().getId()).isEqualTo(newcomer.getId());
    }

    @Test
    void foreignRowsSamePlayerOtherPairAndChangedPreviewAreRejected() {
        var owner = admin();
        var event = event(3, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        var c = single(event, RegistrationStatus.SOLO_SEARCH);
        var d = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        apply(event, owner, pairing(c, d));
        var foreign = single(event(1, owner), RegistrationStatus.CONFIRMED);
        assertThatThrownBy(() -> checked(event, owner, change(Action.WITHDRAW, a, foreign, null))).hasMessage("solo.error.stale");
        assertThatThrownBy(() -> checked(event, owner, change(Action.REPLACE, a, b, a.getPlayer()))).hasMessage("solo.error.self");
        assertThatThrownBy(() -> checked(event, owner, change(Action.REPLACE, a, b, c.getPlayer()))).hasMessage("solo.error.paired");
        var cmd = checked(event, owner, change(Action.WITHDRAW, a, b, null));
        var altered = new Command(cmd.requestId(), Action.CANCEL_PAIR, a.getId(), b.getId(), null, null, false, cmd.expectedState());
        assertThatThrownBy(() -> service.apply(event.getId(), owner, altered)).hasMessage("solo.error.stale");
        assertThat(a.getIsActive()).isTrue();
        assertThat(b.getIsActive()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reserveKeepsOriginalQueueTimeWhenOnePlayerLeavesOrBothLookForPartners(boolean split) {
        var owner = admin();
        var event = event(1, owner);
        var main = single(event, RegistrationStatus.CONFIRMED);
        apply(event, owner, pairing(main, single(event, RegistrationStatus.SOLO_SEARCH)));
        var a = single(event, RegistrationStatus.SOLO_SEARCH);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var queue = b.getQueuedAt();
        assertThat(b.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        var cmd = split ? change(Action.SPLIT, b, a, null) : change(Action.WITHDRAW, a, b, null);
        apply(event, owner, cmd);
        assertThat(b.getQueuedAt()).isEqualTo(queue);
        assertThat(b.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(b.getPartner()).isNull();
        assertThat(a.getIsActive()).isEqualTo(split);
        assertThat(main.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(registrations.countConfirmedPairs(event.getId())).isOne();
        if (split) {
            assertThat(a.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
            assertThat(a.getQueuedAt()).isAfter(queue);
        }
    }

    @Test
    void guestReplacementAndRetryCreateExactlyOneUnpaidGuest() {
        var owner = admin();
        var event = event(1, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        var payment = paid(b, "ARS");
        var count = players.count();
        var guest = new PlayerInput(null, "Учебный", "Гость", "+5491176543210", null);
        var cmd = checked(event, owner, new Command(UUID.randomUUID(), Action.REPLACE, b.getId(), a.getId(),
                guest, null, false, null));
        var result = service.apply(event.getId(), owner, cmd);
        assertThat(service.apply(event.getId(), owner, cmd)).isEqualTo(result);
        assertThat(players.count()).isEqualTo(count + 1);
        var replacement = registrations.findById(result.partnerRegistrationId()).orElseThrow();
        assertThat(replacement.getPlayer().isGuestAccount()).isTrue();
        assertThat(replacement.getPartner().getId()).isEqualTo(a.getPlayer().getId());
        assertThat(replacement.getAttended()).isNotEqualTo(Boolean.TRUE);
        assertThat(payment.getRegistration().getId()).isEqualTo(b.getId());
        assertThat(registrations.countConfirmedPairs(event.getId())).isOne();
    }

    private void acceptTerms(TournamentRegistration a, TournamentRegistration b, boolean late) {
        var now = PairTermsService.now();
        for (var row : List.of(a, b)) {
            row.setPairBookedBy(a.getPlayer().getId());
            row.setPairTermsVersion(1);
            row.setPairTermsAcceptedBy(a.getPlayer().getId());
            row.setPairTermsAcceptedAt(now.minusDays(1));
            row.setPairTermsPricePerPlayer(new BigDecimal("1000.00"));
            row.setPairTermsCurrency("ARS");
            row.setPairTermsFreeUntil(now.plusHours(late ? -1 : 1));
            row.setPairTermsLateFraction(new BigDecimal("0.50"));
        }
        registrations.saveAllAndFlush(List.of(a, b));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acceptedSplitKeepsOriginalConsentAndOnlyTheRetainedPayments(boolean keepBooker) {
        var owner = admin();
        var event = event(1, owner);
        var a = single(event, RegistrationStatus.CONFIRMED);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        acceptTerms(a, b, true);
        var kept = keepBooker ? a : b;
        var other = keepBooker ? b : a;
        var original = a.getPairBookingId();
        var acceptedAt = a.getPairTermsAcceptedAt();
        var booker = a.getPlayer().getId();
        var personal = paid(other, "ARS");
        var held = paid(kept, "ARS");
        held.setAmount(new BigDecimal("400.00"));
        payments.saveAndFlush(held);
        var command = checked(event, owner, change(Action.SPLIT, kept, other, null));
        var impact = service.preview(event.getId(), owner, command).impact();
        assertThat(impact.settlement()).isNull();
        assertThat(impact.splitTerms().lateObligation()).isEqualByComparingTo("1000");
        assertThat(impact.splitTerms().keptPaid()).isEqualByComparingTo("400");
        assertThat(impact.splitTerms().reservePaid()).isEqualByComparingTo("1250.50");
        var result = service.apply(event.getId(), owner, command);
        assertThat(service.apply(event.getId(), owner, command)).isEqualTo(result);
        entities.flush();
        entities.clear();
        var retained = registrations.findById(kept.getId()).orElseThrow();
        var reserve = registrations.findById(other.getId()).orElseThrow();
        assertThat(retained.getPairBookingId()).isEqualTo(original);
        assertThat(retained.getPairTermsAcceptedBy()).isEqualTo(booker);
        assertThat(retained.getPairBookedBy()).isEqualTo(booker);
        assertThat(retained.getPairTermsAcceptedAt()).isEqualToIgnoringNanos(acceptedAt);
        assertThat(retained.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(reserve.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(reserve.getPairBookingId()).isNotNull().isNotEqualTo(original);
        assertThat(reserve.getPairBookedBy()).isNull();
        assertThat(reserve.getPairTermsVersion()).isNull();
        assertThat(reserve.getPairTermsAcceptedBy()).isNull();
        assertThat(reserve.getPairTermsAcceptedAt()).isNull();
        assertThat(payments.findById(personal.getId()).orElseThrow().getPairBookingId())
                .isEqualTo(reserve.getPairBookingId());
        assertThat(payments.findById(held.getId()).orElseThrow().getPairBookingId()).isEqualTo(original);
        assertThat(service.board(event.getId(), owner).departures()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pair_cancellations_db WHERE booking_id=?",
                Long.class, original)).isZero();
        var remove = new Command(UUID.randomUUID(), Action.REMOVE, retained.getId(), null, null, null, false, null);
        var quote = service.preview(event.getId(), owner, remove).impact().settlement();
        assertThat(quote.alreadyPaid()).isEqualByComparingTo("400");
        assertThat(quote.remainingDue()).isEqualByComparingTo("600");
    }

    @Test
    void reserveSplitRetainsTermsWithoutGrantingAnotherPlaceAndRequiresFreshPaymentPreview() {
        var owner = admin();
        var event = event(1, owner);
        apply(event, owner, pairing(single(event, RegistrationStatus.CONFIRMED), single(event, RegistrationStatus.SOLO_SEARCH)));
        var a = single(event, RegistrationStatus.SOLO_SEARCH);
        var b = single(event, RegistrationStatus.SOLO_SEARCH);
        apply(event, owner, pairing(a, b));
        acceptTerms(a, b, false);
        var queued = b.getQueuedAt();
        var cmd = change(Action.SPLIT, b, a, null);
        var stale = checked(event, owner, cmd);
        paid(a, "ARS");
        assertThatThrownBy(() -> service.apply(event.getId(), owner, stale)).hasMessage("solo.error.stale");
        assertThat(a.getPartner()).isNotNull();
        apply(event, owner, cmd);
        assertThat(b.getQueuedAt()).isEqualTo(queued);
        assertThat(b.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(a.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(b.getPairTermsVersion()).isEqualTo(1);
        assertThat(a.getPairTermsVersion()).isNull();
        assertThat(registrations.countConfirmedPairs(event.getId())).isOne();
    }
}
