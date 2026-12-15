package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Input;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.exception.CanchaSettingsException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.scheduling.enabled=false", "app.analytics.meta.enabled=false",
        "cancha.booking.web.enabled=true", "telegram.players.booking.tariffs.enabled=true",
        "telegram.players.booking.tariffs.pilot-enabled=false",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=test", "spring.mail.password=test",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
@AutoConfigureMockMvc
@Transactional
class CanchaBookingSettingsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CanchaBookingSettingsService settings;
    @Autowired AdminTournamentCreationService creation;
    @Autowired CanchaBookingStore store;
    @Autowired TournamentRepository events;
    @Autowired ClubRepository clubs;
    @Autowired OwnerFixtures owners;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;
    private Owner actor;
    private Tournament event;

    @BeforeEach
    void prepare() {
        actor = owner(OwnerRole.ORGANIZER);
        var venue = clubs.saveAndFlush(Club.builder().nombre("QA " + UUID.randomUUID()).isActive(true).build());
        event = events.saveAndFlush(Tournament.builder().ownerId(actor.getId()).createdBy(actor.getId())
                .clubId(venue.getId()).nombre("QA Cancha").fechaInicio(LocalDate.now().plusDays(10))
                .horaInicio(LocalTime.NOON).timeZone("America/Argentina/Buenos_Aires").durationMinutes(300)
                .generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.TODOS).tipo(TournamentType.CANCHA_ABIERTA)
                .modalidad(Modalidad.INDIVIDUAL).cupoMax(16).precio(new BigDecimal("35000")).moneda("ARS")
                .contactoOrganizador("+5491123456789").estado(TournamentStatus.REGISTRO_ABIERTO).isActive(true).build());
    }

    @Test
    void publicationRequiresSavedOfferAndExactRevisionAndRights() throws Exception {
        var base = settings.read(event.getId(), actor).input();
        var offer = base.offer();
        var disabled = new Input(base.revision(), base.startsAt(), base.timeZone(), base.tariffs(),
                new CanchaBookingSettings.Offer(false, offer.percentage(), offer.hoursBefore(), offer.endsAtLocal(), offer.channels(), offer.tariffCodes()));
        var saved = settings.save(event.getId(), disabled, actor);
        var input = new CanchaBookingSettings.Publication(saved.input().revision(), saved.input().startsAt(), saved.input().timeZone());
        mvc.perform(post(url() + "/publish").with(user(actor)).contentType("application/json").content(body(input)))
                .andExpect(status().isForbidden());
        mvc.perform(post(url() + "/publish").with(user(owner(OwnerRole.ORGANIZER))).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isForbidden());
        mvc.perform(post(url() + "/publish").with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.publishedRevision").value(2)).andExpect(jsonPath("$.input.offer.enabled").value(false));
        assertThat(store.configuration(event.getId()).orElseThrow().offer().enabled()).isFalse();
        mvc.perform(post(url() + "/publish").with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/admin/tournaments/" + event.getId() + "/booking-prices").with(user(actor)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/admin/tournaments/" + event.getId() + "/booking-prices").with(user(owner(OwnerRole.ORGANIZER))))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicationAllowsSavedDiscountButRejectsChangedSchedule() throws Exception {
        var saved = settings.save(event.getId(), input(), actor);
        assertThat(saved.publishAvailable()).isTrue();
        var input = new CanchaBookingSettings.Publication(saved.input().revision(), saved.input().startsAt(), saved.input().timeZone());
        assertThat(store.configuration(event.getId())).isEmpty();
        event.setHoraInicio(LocalTime.of(16, 0)); events.saveAndFlush(event);
        mvc.perform(post(url() + "/publish").with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isConflict());
        assertThat(store.configuration(event.getId())).isEmpty();
        event.setHoraInicio(LocalTime.NOON); events.saveAndFlush(event);
        mvc.perform(post(url() + "/publish").with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publishedRevision").value(2))
                .andExpect(jsonPath("$.input.offer.enabled").value(true));
        var config = store.configuration(event.getId()).orElseThrow();
        assertThat(config.offer()).isEqualTo(store.settings(event.getId()).orElseThrow().offer());
        assertThat(config.offer().deadline(saved.input().startsAt())).isEqualTo(saved.input().startsAt().minusSeconds(48 * 3600));
        assertThat(settings.read(event.getId(), actor).prices()).extracting(CanchaBookingPricing.Price::finalAmount)
                .containsExactlyInAnyOrder(new BigDecimal("27000.00"), new BigDecimal("36000.00"));
        mvc.perform(get("/api/tournaments/" + event.getId() + "/booking-prices"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tariffs[0].earlyBooking").value(false));
    }

    @Test
    void accessRequiresEventRightsAndCsrf() throws Exception {
        mvc.perform(get(url()).accept("application/json")).andExpect(status().isUnauthorized());
        for (var rejected : List.of(owner(OwnerRole.ORGANIZER), owner(OwnerRole.CLUB_ADMIN), owner(OwnerRole.ADMIN))) {
            mvc.perform(get(url()).with(user(rejected)).accept("application/json")).andExpect(status().isForbidden());
            mvc.perform(put(url()).with(user(rejected)).with(csrf()).contentType("application/json").content(body(input())))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(put(url()).with(user(actor)).contentType("application/json").content(body(input())))
                .andExpect(status().isForbidden());
        mvc.perform(get(url()).with(user(owner(OwnerRole.SUPER_ADMIN)))).andExpect(status().isOk());
        assertThat(store.settings(event.getId())).isEmpty();
    }

    @Test
    void presetAndPreviewDoNotActivateOrWriteAndSavedDraftPersists() throws Exception {
        mvc.perform(get(url()).with(user(actor))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.input.revision").value(0)).andExpect(jsonPath("$.input.offer.enabled").value(false));
        var input = input();
        mvc.perform(post(url() + "/preview").with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false));
        assertThat(store.settings(event.getId())).isEmpty();
        mvc.perform(put(url()).with(user(actor)).with(csrf()).contentType("application/json").content(body(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.input.revision").value(1)).andExpect(jsonPath("$.publishedRevision").value(0));
        assertThat(store.configuration(event.getId())).isEmpty();
        assertThat(store.settings(event.getId()).orElseThrow().offer().enabled()).isTrue();
        assertThat(settings.read(event.getId(), actor).prices()).extracting(CanchaBookingPricing.Price::finalAmount)
                .containsExactlyInAnyOrder(new BigDecimal("27000.00"), new BigDecimal("36000.00"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cancha_booking_cycles WHERE event_id=?", Long.class, event.getId())).isZero();
    }

    @Test
    void latestDraftDoesNotReplacePublishedConfiguration() {
        store.configure(event.getId(), 0, new Configuration(1, CanchaBookingPricing.standardTariffs(), Offer.disabled()), actor.getId(), Instant.now());
        settings.save(event.getId(), enabled(settings.read(event.getId(), actor).input()), actor);
        assertThat(store.settings(event.getId()).orElseThrow().revision()).isEqualTo(2);
        assertThat(store.configuration(event.getId()).orElseThrow().revision()).isEqualTo(1);
        assertThat(store.configuration(event.getId()).orElseThrow().offer().enabled()).isFalse();
    }

    @Test
    void staleRevisionAndChangedScheduleCannotOverwrite() throws Exception {
        var old = input();
        settings.save(event.getId(), old, actor);
        mvc.perform(put(url()).with(user(actor)).with(csrf()).param("lang", "ru").contentType("application/json").content(body(old)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_SETTINGS_CONFLICT"));
        var current = settings.read(event.getId(), actor).input();
        event.setHoraInicio(LocalTime.of(15, 0)); events.saveAndFlush(event);
        mvc.perform(post(url() + "/preview").with(user(actor)).with(csrf()).contentType("application/json").content(body(current)))
                .andExpect(status().isConflict());
        assertThat(store.settings(event.getId()).orElseThrow().revision()).isEqualTo(1);
    }

    @Test
    void invalidAmountsChannelsAndDeadlineNeverSave() throws Exception {
        var base = input();
        var invalids = List.of(
                new Input(0, base.startsAt(), base.timeZone(), List.of(new CanchaBookingSettings.Tariff("THREE_HOURS", new BigDecimal("-1"), true), base.tariffs().get(1)), base.offer()),
                offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), null,
                        LocalDateTime.ofInstant(base.startsAt(), ZoneId.of(base.timeZone())), Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS"))),
                offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), 48, null, Set.of(Channel.UNKNOWN), Set.of("THREE_HOURS"))),
                offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("101"), 48, null, Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS"))),
                offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), 48, LocalDateTime.now(), Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS"))));
        for (var invalid : invalids) {
            mvc.perform(put(url()).with(user(actor)).with(csrf()).contentType("application/json").content(body(invalid)))
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BOOKING_SETTINGS_INVALID"));
        }
        assertThat(store.settings(event.getId())).isEmpty();
    }

    @Test
    void absoluteDeadlineUsesEventZoneAndCanBeCorrectedAfterRescheduling() {
        var base = input();
        var local = event.getFechaInicio().minusDays(1).atTime(12, 0);
        settings.save(event.getId(), offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), null,
                local, Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS"))), actor);
        assertThat(store.settings(event.getId()).orElseThrow().offer().endsAt())
                .isEqualTo(local.atZone(ZoneId.of(base.timeZone())).toInstant());
        var saved = settings.read(event.getId(), actor);
        settings.publish(event.getId(), new CanchaBookingSettings.Publication(saved.input().revision(),
                saved.input().startsAt(), saved.timeZone()), actor);
        var published = store.configuration(event.getId()).orElseThrow();
        var deadline = local.atZone(ZoneId.of(base.timeZone())).toInstant();
        assertThat(published.offer().endsAt()).isEqualTo(deadline);
        assertThat(CanchaBookingPricing.calculate(published, "THREE_HOURS", Channel.TELEGRAM,
                base.startsAt(), deadline, true).finalAmount()).isEqualByComparingTo("27000");
        assertThat(CanchaBookingPricing.calculate(published, "THREE_HOURS", Channel.TELEGRAM,
                base.startsAt(), deadline.plusNanos(1), true).finalAmount()).isEqualByComparingTo("30000");
        event.setFechaInicio(event.getFechaInicio().minusDays(3)); events.saveAndFlush(event);
        var moved = settings.read(event.getId(), actor).input();
        assertThatCode(() -> settings.save(event.getId(), offer(moved, base.offer()), actor)).doesNotThrowAnyException();
    }

    @Test
    void unsupportedEventCannotHaveSettings() throws Exception {
        event.setTipo(TournamentType.AMERICANO); events.saveAndFlush(event);
        mvc.perform(get(url()).with(user(actor))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BOOKING_SETTINGS_UNSUPPORTED"));
    }

    @Test
    void copyRetainsTariffsAndRelativeDeadlineButResetsAbsoluteOffer() {
        var base = input();
        settings.save(event.getId(), base, actor);
        var relative = creation.create(copyForm(), actor);
        var draft = store.settings(relative.getId()).orElseThrow();
        assertThat(draft.tariffs()).isEqualTo(store.settings(event.getId()).orElseThrow().tariffs());
        assertThat(draft.offer().enabled()).isTrue();
        assertThat(settings.read(relative.getId(), actor).deadline()).isEqualTo(
                settings.read(event.getId(), actor).deadline().plusSeconds(7 * 86400));
        assertThat(store.configuration(relative.getId())).isEmpty();
        var current = settings.read(event.getId(), actor).input();
        settings.save(event.getId(), offer(current, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), null,
                event.getFechaInicio().minusDays(1).atTime(12, 0), Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS"))), actor);
        var absolute = creation.create(copyForm(), actor);
        assertThat(store.settings(absolute.getId()).orElseThrow().offer().enabled()).isFalse();
        assertThat(store.settings(absolute.getId()).orElseThrow().offer().hoursBefore()).isEqualTo(48);
        assertThat(store.configuration(absolute.getId())).isEmpty();
    }

    @Test
    void forgedCopySourceCannotCreateEvent() {
        var other = owner(OwnerRole.ORGANIZER);
        long count = events.count();
        assertThatThrownBy(() -> creation.create(copyForm(), other)).isInstanceOf(AccessDeniedException.class);
        assertThat(events.count()).isEqualTo(count);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failureSavingCopiedDraftRollsBackTheNewEvent() {
        settings.save(event.getId(), input(), actor);
        long count = events.count();
        jdbc.execute("""
                CREATE FUNCTION qa_reject_booking_copy() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'QA copy failure'; END $$
                """);
        jdbc.execute("CREATE TRIGGER qa_booking_copy BEFORE INSERT ON cancha_booking_configurations FOR EACH ROW WHEN (NEW.event_id <> "
                + event.getId() + ") EXECUTE FUNCTION qa_reject_booking_copy()");
        try {
            assertThatThrownBy(() -> creation.create(copyForm(), actor)).isInstanceOf(DataAccessException.class);
            assertThat(events.count()).isEqualTo(count);
            assertThat(store.settings(event.getId()).orElseThrow().revision()).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER qa_booking_copy ON cancha_booking_configurations");
            jdbc.execute("DROP FUNCTION qa_reject_booking_copy()");
            jdbc.update("DELETE FROM cancha_booking_tariffs WHERE event_id=?", event.getId());
            jdbc.update("DELETE FROM cancha_booking_configurations WHERE event_id=?", event.getId());
            events.deleteById(event.getId());
            owners.deleteById(actor.getId());
            clubs.deleteById(event.getClubId());
        }
    }

    private Input input() { return enabled(settings.read(event.getId(), actor).input()); }
    private Input enabled(Input base) {
        return offer(base, new CanchaBookingSettings.Offer(true, new BigDecimal("10"), 48, null,
                Set.of(Channel.TELEGRAM), Set.of("THREE_HOURS", "FIVE_HOURS")));
    }
    private Input offer(Input base, CanchaBookingSettings.Offer offer) {
        return new Input(base.revision(), base.startsAt(), base.timeZone(), base.tariffs(), offer);
    }
    private String url() { return "/api/admin/tournaments/" + event.getId() + "/booking-settings"; }
    private String body(Object input) { return json.writeValueAsString(input); }
    private Owner owner(OwnerRole role) {
        return owners.saveAndFlush(Owner.builder().email(UUID.randomUUID() + "@example.test").password("synthetic-only")
                .firstName("QA").lastName("Booking").role(role).isActive(true).build());
    }
    private TournamentDto copyForm() {
        return TournamentDto.builder().canchaBookingCopySourceId(event.getId()).clubId(event.getClubId())
                .fechaInicio(event.getFechaInicio().plusDays(7)).horaInicio(event.getHoraInicio())
                .timeZone(event.getTimeZone()).durationMinutes(300).generoFormato(GenderFormat.MIXTO).categoriaNivel("TODOS")
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL).cupoMax(16).precio(event.getPrecio())
                .moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("+5491123456789").build();
    }
}
