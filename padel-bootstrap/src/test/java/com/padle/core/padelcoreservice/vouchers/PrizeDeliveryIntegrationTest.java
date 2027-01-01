package com.padle.core.padelcoreservice.vouchers;

import com.padle.core.application.vouchers.VoucherLog;
import com.padle.core.application.vouchers.VoucherPodium;
import com.padle.core.application.vouchers.VoucherService;
import com.padle.core.application.vouchers.VoucherStore;
import com.padle.core.application.tournament.*;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static org.assertj.core.api.Assertions.*;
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
class PrizeDeliveryIntegrationTest {
    @Autowired VoucherService service;
    @Autowired VoucherLog log;
    @Autowired OwnerFixtures owners;
    @Autowired TournamentRepository events;
    @Autowired ClubRepository clubs;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean VoucherPodium results;
    @MockitoBean VoucherStore.Templates templates;

    private final java.util.ArrayList<Long> ownerIds = new java.util.ArrayList<>();
    private Tournament tournament;

    private Owner owner(OwnerRole role) {
        var saved = owners.saveAndFlush(Owner.builder().email(UUID.randomUUID()+"@example.test").password("test")
                .firstName("Учебный").lastName("Организатор").role(role).isActive(true).build());
        ownerIds.add(saved.getId());
        return saved;
    }
    private Tournament event(int capacity, Owner owner) {
        var club=clubs.saveAndFlush(Club.builder().nombre("Учебная площадка "+UUID.randomUUID()).isActive(true).build());
        return events.saveAndFlush(Tournament.builder().nombre("Проверка выдачи призов")
                .ownerId(owner.getId()).clubId(club.getId()).fechaInicio(LocalDate.now().plusDays(1)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(capacity).precio(new BigDecimal("1000"))
                .moneda("ARS").estado(TournamentStatus.FINALIZADO).contactoOrganizador("test@example.test").build());
    }

    @AfterEach
    void cleanup() {
        if (tournament != null) {
            long id = tournament.getId();
            jdbc.update("DELETE FROM prize_delivery_attempts WHERE code IN (SELECT code FROM prize_vouchers WHERE tournament_id=?)",id);
            jdbc.update("DELETE FROM prize_voucher_history WHERE code IN (SELECT code FROM prize_vouchers WHERE tournament_id=?)",id);
            jdbc.update("DELETE FROM prize_vouchers WHERE tournament_id=?",id);
            events.deleteById(id);
            clubs.deleteById(tournament.getClubId());
        }
        owners.deleteAllById(ownerIds);
    }

    @Test
    void authenticatedOwnerOnlyAndCsrf() throws Exception {
        var admin = owner(OwnerRole.CLUB_ADMIN);
        tournament = event(8,admin);
        var other = owner(OwnerRole.CLUB_ADMIN);
        String url = "/admin/tournaments/" + tournament.getId() + "/vouchers";
        mvc.perform(get(url+"/deliveries").with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.botEnabled").value(false)).andExpect(jsonPath("$.remindersEnabled").value(false));
        for (String path : List.of("/register", "/deliveries", "/zip", "/"+UUID.randomUUID()+"/png")) {
            mvc.perform(get(url+path).with(user(other)).accept("application/json"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(get(url+path).with(user(other))).andExpect(redirectedUrl("/error/403"));
        }
        mvc.perform(get(url+"/register").accept("application/json"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        String action = url+"/"+UUID.randomUUID()+"/telegram";
        mvc.perform(post(action).with(user(admin)).contentType("application/json").content("{}"))
                .andExpect(redirectedUrl("/error/403"));
        mvc.perform(post(action).with(user(admin)).accept("application/json").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(post(action).with(user(other)).with(csrf()).accept("application/json").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void concurrentIssueRollbackAndDurableReservation() throws Exception {
        var admin = owner(OwnerRole.CLUB_ADMIN);
        tournament = event(8,admin);
        long id = tournament.getId();
        var today = LocalDate.now(ZoneOffset.UTC);
        var podium = new Podium(id,"Open","C7","Club",today,"UTC",1,List.of(
                new Winner("p1",1L,1,"Luz","es"), new Winner("p2",2L,2,"Ivan","ru")));
        when(results.read(id)).thenReturn(podium);
        when(templates.enabled(admin.getId())).thenReturn(true);
        var prize = new Prize(Kind.VOUCHER,Basis.PERSON,BigDecimal.TEN,"");
        var draft = new Draft(prize,prize,today.plusMonths(3),List.of("es","ru"));
        var confirm = new Confirmation(draft,service.review(id,draft).version(),UUID.randomUUID(),false);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertThat(service.issue(id,admin.getId(),confirm).entries()).hasSize(2);
            tx.setRollbackOnly();
        });
        assertThat(service.register(id).entries()).isEmpty();
        var start = new CyclicBarrier(2);
        Callable<VoucherService.Register> work = () -> {
            start.await(10,TimeUnit.SECONDS);
            return service.issue(id,admin.getId(),confirm);
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var one = pool.submit(work);
            var two = pool.submit(work);
            var register = one.get(30,TimeUnit.SECONDS);
            assertThat(two.get(30,TimeUnit.SECONDS).entries()).isEqualTo(register.entries());
            assertThat(register.history()).hasSize(2);
            var code = register.entries().get(0).document().code();
            assertThat(service.png(id,code)).startsWith((byte)137,(byte)80);
            var due = new VoucherLog.Due(id,code);
            var future = OffsetDateTime.now(ZoneOffset.UTC).plusMonths(3).minusDays(1);
            assertThat(log.due(future)).contains(due);
            UUID attempt = UUID.randomUUID();
            log.start(code,VoucherLog.Purpose.REMINDER,VoucherLog.Channel.TELEGRAM,attempt,null);
            assertThat(log.due(future)).doesNotContain(due);
            log.finish(attempt,VoucherLog.State.SENT,1L,null);
            assertThat(log.list(id).get(0).state()).isEqualTo(VoucherLog.State.SENT);
            assertThatThrownBy(() -> log.start(code,VoucherLog.Purpose.REMINDER,VoucherLog.Channel.EMAIL,
                    UUID.randomUUID(),null)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        } finally {
            pool.shutdownNow();
        }
    }
}
