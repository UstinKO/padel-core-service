package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.community.AwardModels.*;
import com.padle.core.application.community.AwardService;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.community.JdbcAwardStore;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
        "app.community.awards.open=true","app.community.awards.closes-at=2099-01-01T00:00:00Z",
        "app.community.awards.self-voting=FORBIDDEN","app.analytics.meta.enabled=false","app.analytics.meta.access-token=",
        "spring.mail.username=","spring.mail.password=","disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false","spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test","recaptcha.site-key=test","recaptcha.secret-key=test"
})
@AutoConfigureMockMvc
@Transactional
class AwardIntegrationTest {
    private static final long EVENT = 226;
    private static final long ORGANIZER = 184350;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AwardService awards;
    @Autowired PlayerRepository players;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    @MockitoBean EmailService email;
    @Test void resultsRequireEventManagementAndExposeOnlyAggregatedChoices() throws Exception {
        event();
        var voter = player(); var target = player();
        awards.vote(voter.getId(), Category.STABILITY, target.getId(), 0);
        var path = "/api/admin/community/awards/results";
        mvc.perform(get(path).accept("application/json")).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(playerUser(voter)).accept("application/json")).andExpect(status().isForbidden());
        for (var role : List.of(OwnerRole.ORGANIZER, OwnerRole.CLUB_ADMIN)) {
            mvc.perform(get(path).with(user(owner(ORGANIZER + 1, role))).accept("application/json"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(path).with(user(owner(ORGANIZER, OwnerRole.ORGANIZER))).accept("application/json"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.year").value(2026)).andExpect(jsonPath("$.categories.length()").value(5L))
                .andExpect(jsonPath("$.categories[0].totalVotes").value(1L))
                .andExpect(jsonPath("$.categories[0].candidates[0].candidate.id").value(target.getId()))
                .andExpect(jsonPath("$.categories[0].candidates[0].leader").value(true))
                .andExpect(content().string(not(containsString("voterId"))))
                .andExpect(content().string(not(containsString("example.test"))))
                .andExpect(content().string(not(containsString("proposals"))));
        for (var role : List.of(OwnerRole.SUPER_ADMIN, OwnerRole.ADMIN)) {
            mvc.perform(get(path).with(user(owner(ORGANIZER + 1, role))).accept("application/json"))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/players/me/awards").with(playerUser(voter)))
                .andExpect(jsonPath("$.categories").doesNotExist()).andExpect(jsonPath("$.totals").doesNotExist());
        mvc.perform(get("/community/awards/2026")).andExpect(model().attributeDoesNotExist("results", "totals"));

        var adminPage = "/admin/community/awards";
        mvc.perform(get(adminPage).with(user(owner(ORGANIZER + 1, OwnerRole.ORGANIZER))))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/error/403"));
        mvc.perform(get(adminPage).with(user(owner(ORGANIZER, OwnerRole.ORGANIZER))))
                .andExpect(status().isOk()).andExpect(view().name("community/awards-admin"))
                .andExpect(header().string("Cache-Control", "no-store, no-transform"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")));
    }
    @Test void resultsCountOnlyCurrentChoicesAndSeparateYearsCategoriesAndGuest() throws Exception {
        event();
        var first = player(); var second = player(); var target = player(); var replacement = player();
        awards.vote(first.getId(), Category.STABILITY, target.getId(), 0);
        awards.vote(first.getId(), Category.STABILITY, target.getId(), 0);
        awards.vote(first.getId(), Category.STABILITY, replacement.getId(), 1);
        awards.vote(second.getId(), Category.STABILITY, replacement.getId(), 0);
        awards.vote(first.getId(), Category.DREAM_PARTNER, target.getId(), 0);
        awards.vote(first.getId(), Category.DREAM_PARTNER, null, "nikita-khvostikov", 1);
        new JdbcAwardStore(jdbc).save(2025, second.getId(), Category.STABILITY, target.getId(), 1);
        long before = jdbc.queryForObject("SELECT count(*) FROM community_award_vote", Long.class);
        var result = awards.results();
        var stability = result.categories().get(0);
        assertThat(stability.totalVotes()).isEqualTo(2);
        assertThat(stability.candidates().get(0).candidate().id()).isEqualTo(replacement.getId());
        assertThat(stability.candidates().get(0).votes()).isEqualTo(2);
        assertThat(stability.candidates()).filteredOn(row -> target.getId().equals(row.candidate().id()))
                .singleElement().satisfies(row -> assertThat(row.votes()).isZero());
        var partners = result.categories().get(2);
        assertThat(partners.totalVotes()).isEqualTo(1);
        assertThat(partners.candidates().get(0).candidate().guestCandidateKey()).isEqualTo("nikita-khvostikov");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote", Long.class)).isEqualTo(before);
        assertThat(awards.results().categories()).isEqualTo(result.categories());
    }
    @Test void breakdownRequiresTheSameManagementRightsAndNeverExposesContacts() throws Exception {
        event();
        var voter = player(); var target = player();
        awards.vote(voter.getId(), Category.STABILITY, target.getId(), 0);
        var path = "/api/admin/community/awards/results/STABILITY/votes";
        mvc.perform(get(path).accept("application/json")).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(playerUser(voter)).accept("application/json"))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(owner(ORGANIZER + 1, OwnerRole.ORGANIZER))).accept("application/json"))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(owner(ORGANIZER + 1, OwnerRole.CLUB_ADMIN))).accept("application/json"))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(owner(ORGANIZER, OwnerRole.ORGANIZER))).accept("application/json"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.votes[0].voterId").value(voter.getId()))
                .andExpect(jsonPath("$.votes[0].voterName").value("Awards Test"))
                .andExpect(jsonPath("$.votes[0].candidate.id").value(target.getId()))
                .andExpect(jsonPath("$.votes[0].updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.reconciled").value(true))
                .andExpect(content().string(not(containsString("example.test"))))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("telefono"))));
        for (var role : List.of(OwnerRole.SUPER_ADMIN, OwnerRole.ADMIN)) {
            mvc.perform(get(path).with(user(owner(ORGANIZER + 1, role))))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/players/me/awards").with(playerUser(voter)))
                .andExpect(content().string(not(containsString("voterName"))))
                .andExpect(content().string(not(containsString("reconciled"))));
    }
    @Test void breakdownIncludesInactiveVotersAndOnlyTheCurrentChoiceInTheRequestedScope() {
        var first = player(); var second = player(); var target = player(); var replacement = player();
        awards.vote(first.getId(), Category.STABILITY, target.getId(), 0);
        awards.vote(first.getId(), Category.STABILITY, target.getId(), 0);
        awards.vote(first.getId(), Category.STABILITY, replacement.getId(), 1);
        awards.vote(second.getId(), Category.STABILITY, replacement.getId(), 0);
        awards.vote(first.getId(), Category.DREAM_PARTNER, null, "nikita-khvostikov", 0);
        new JdbcAwardStore(jdbc).save(2025, second.getId(), Category.STABILITY, target.getId(), 1);
        second.setActivo(false); players.saveAndFlush(second);
        long before = jdbc.queryForObject("SELECT count(*) FROM community_award_vote", Long.class);
        var stability = awards.voteBreakdown(Category.STABILITY);
        assertThat(stability.reconciled()).isTrue();
        assertThat(stability.voterCount()).isEqualTo(2);
        assertThat(stability.votes()).extracting(VoteDetail::voterId)
                .containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(stability.votes()).allSatisfy(vote -> {
            assertThat(vote.candidate().id()).isEqualTo(replacement.getId());
            assertThat(vote.updatedAt()).isNotNull();
        });
        var partners = awards.voteBreakdown(Category.DREAM_PARTNER);
        assertThat(partners.reconciled()).isTrue();
        assertThat(partners.votes()).singleElement().satisfies(vote ->
                assertThat(vote.candidate().guestCandidateKey()).isEqualTo("nikita-khvostikov"));
        assertThat(awards.voteBreakdown(Category.FIRE_ON_COURT).votes()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote", Long.class)).isEqualTo(before);
    }
    @Test void publicPageOnlyProvidesCandidatesAndAnonymousVotingIsRejected() throws Exception {
        var target=player();
        var before=jdbc.queryForObject("SELECT count(*) FROM community_award_vote",Long.class);
        mvc.perform(get("/community/awards/2026").param("lang","ru"))
                .andExpect(status().isOk()).andExpect(model().attributeExists("awardCandidates"))
                .andExpect(model().attributeDoesNotExist("votes","voterId","totals","proposals"));
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(csrf()).accept("application/json")
                .contentType("application/json").content(choice(target.getId(),0)))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote",Long.class)).isEqualTo(before);
    }
    @Test void accountCsrfPrivateVotesAndReplacement() throws Exception {
        var voter=player();var target=player();var other=player();
        mvc.perform(get("/api/players/me/awards").accept("application/json")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).contentType("application/json")
                .content(choice(target.getId(),0))).andExpect(status().isForbidden());
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content(choice(target.getId(),0))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content(choice(other.getId(),0))).andExpect(status().isConflict());
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content(choice(other.getId(),1))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(get("/api/players/me/awards").with(playerUser(target))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.votes.length()").value(0L))
                .andExpect(jsonPath("$.totals").doesNotExist()).andExpect(jsonPath("$.winners").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote WHERE voter_id=?",Long.class,voter.getId())).isEqualTo(1);
    }
    @Test void eligibilityAndSuggestionsArePrivateAndSearchOmitsContact() throws Exception {
        var voter=player();var target=player();
        mvc.perform(get("/api/players/me/awards/DREAM_PARTNER/candidates").param("q","Awards").with(playerUser(voter)))
                .andExpect(status().isOk()).andExpect(content().string(not(containsString("example.test"))))
                .andExpect(content().string(not(containsString("telefono"))));
        mvc.perform(put("/api/players/me/awards/WOMEN_PLAYER_YEAR").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content(choice(target.getId(),0))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/community/awards/proposals").with(playerUser(voter))).andExpect(status().isForbidden());
        mvc.perform(post("/api/players/me/awards/proposals").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"text\":\"Private idea\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/players/me/awards").with(playerUser(voter))).andExpect(content().string(not(containsString("Private idea"))));
    }
    @Test
    void eligibilityWritesRequireEventManagementAndRecordTheOrganizer() throws Exception {
        event();
        var target = player();
        var path = "/api/admin/community/awards/eligibility/" + target.getId();
        var admission = "{\"voter\":true,\"candidate\":true}";
        mvc.perform(put(path).with(user(owner(ORGANIZER + 1, OwnerRole.ORGANIZER))).with(csrf())
                        .accept("application/json").contentType("application/json").content(admission))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(owner(ORGANIZER, OwnerRole.ORGANIZER))).with(csrf())
                        .accept("application/json").contentType("application/json").content(admission))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        assertThat(jdbc.queryForObject("""
                SELECT actor_id FROM community_award_eligibility
                WHERE award_year=2026 AND player_id=?
                """, Long.class, target.getId())).isEqualTo(ORGANIZER);
    }

    @Test void arbitraryCandidateIsSearchableAndSharedAfterSaveInEveryCategory() throws Exception {
        var voter=player();var otherVoter=player();var target=player();var replacement=player();
        target.setNombre("Max");target.setApellido("AwardsSearch"+UUID.randomUUID());players.saveAndFlush(target);
        for (var category:Category.values()) {
            var path="/api/players/me/awards/"+category;
            mvc.perform(get(path+"/candidates").param("q","Max "+target.getApellido()).with(playerUser(voter)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(target.getId()));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_suggestion WHERE candidate_id=? AND category=?",
                    Long.class,target.getId(),category.name())).isZero();
            mvc.perform(put(path).with(playerUser(voter)).with(csrf()).contentType("application/json")
                    .content(choice(target.getId(),0))).andExpect(status().isOk());
            mvc.perform(put(path).with(playerUser(voter)).with(csrf()).contentType("application/json")
                    .content(choice(target.getId(),0))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
            mvc.perform(put(path).with(playerUser(voter)).with(csrf()).contentType("application/json")
                    .content(choice(replacement.getId(),1))).andExpect(status().isOk());
            assertThat(awards.overview(otherVoter.getId()).ballots().stream().filter(b->b.category()==category).findFirst().orElseThrow().suggestions())
                    .extracting(Candidate::id).contains(target.getId(),replacement.getId());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_suggestion WHERE candidate_id=? AND category=?",
                    Long.class,target.getId(),category.name())).isEqualTo(1);
        }
        assertThat(awards.overview(otherVoter.getId()).votes()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_eligibility WHERE player_id IN (?,?)",
                Long.class,voter.getId(),target.getId())).isZero();
    }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void failedSuggestionRollsBackTheVoteAndRetainsThePreviousSelection() {
        var voter=player();var target=player();var replacement=player();
        var constraint="award_suggestion_qa_"+voter.getId();
        try {
            awards.vote(voter.getId(),Category.STABILITY,target.getId(),0);
            jdbc.execute("ALTER TABLE community_award_suggestion ADD CONSTRAINT "+constraint+
                    " CHECK(candidate_id <> "+replacement.getId()+")");
            assertThatThrownBy(()->awards.vote(voter.getId(),Category.STABILITY,replacement.getId(),1))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(awards.overview(voter.getId()).votes()).singleElement().satisfies(v->{
                assertThat(v.candidateId()).isEqualTo(target.getId());assertThat(v.version()).isEqualTo(1);
            });
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_suggestion WHERE candidate_id=?",
                    Long.class,replacement.getId())).isZero();
        } finally {
            jdbc.execute("ALTER TABLE community_award_suggestion DROP CONSTRAINT IF EXISTS "+constraint);
            jdbc.update("DELETE FROM community_award_vote WHERE voter_id=?",voter.getId());
            players.deleteById(voter.getId());players.deleteById(target.getId());players.deleteById(replacement.getId());
        }
    }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentFirstVotesSerializeAndPersistOneVote() throws Exception {
        var voter=player();var target=player();
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var one=pool.submit(()->{gate.await();return awards.vote(voter.getId(),Category.DREAM_PARTNER,target.getId(),0);});
            var two=pool.submit(()->{gate.await();return awards.vote(voter.getId(),Category.DREAM_PARTNER,target.getId(),0);});
            gate.countDown();assertThat(one.get(10,TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(two.get(10,TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote WHERE voter_id=?",Long.class,voter.getId())).isEqualTo(1);
        } finally {
            pool.shutdownNow();jdbc.update("DELETE FROM community_award_vote WHERE voter_id=?",voter.getId());
            players.deleteById(voter.getId());players.deleteById(target.getId());
        }
    }
    @Test void guestVotePersistsWithoutAProfileAndCanReplaceAProfileVote() throws Exception {
        var voter=player();var target=player();
        var profilesBefore=jdbc.queryForObject("SELECT count(*) FROM player_padel_db",Long.class);
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"guestCandidateKey\":\"nikita-khvostikov\",\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.guestCandidateKey").value("nikita-khvostikov"))
                .andExpect(jsonPath("$.candidateName").value("Nikita Khvostikov")).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"guestCandidateKey\":\"nikita-khvostikov\",\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertThat(awards.overview(voter.getId()).votes()).singleElement().satisfies(v->{
            assertThat(v.candidateId()).isNull();assertThat(v.guestCandidateKey()).isEqualTo("nikita-khvostikov");
        });
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content(choice(target.getId(),1))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"guestCandidateKey\":\"nikita-khvostikov\",\"version\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        mvc.perform(put("/api/players/me/awards/FIRE_ON_COURT").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"guestCandidateKey\":\"nikita-khvostikov\",\"version\":0}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/players/me/awards/DREAM_PARTNER").with(playerUser(voter)).with(csrf()).contentType("application/json")
                .content("{\"guestCandidateKey\":\"made-up-person\",\"version\":3}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote WHERE voter_id=?",Long.class,voter.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_padel_db",Long.class)).isEqualTo(profilesBefore);
    }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentGuestVotesCreateOnlyOnePersistentChoice() throws Exception {
        var voter=player();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var one=pool.submit(()->{gate.await();return awards.vote(voter.getId(),Category.DREAM_PARTNER,null,"nikita-khvostikov",0);});
            var two=pool.submit(()->{gate.await();return awards.vote(voter.getId(),Category.DREAM_PARTNER,null,"nikita-khvostikov",0);});
            gate.countDown();assertThat(one.get(10,TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(two.get(10,TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_vote WHERE voter_id=?",Long.class,voter.getId())).isEqualTo(1);
        } finally {
            pool.shutdownNow();jdbc.update("DELETE FROM community_award_vote WHERE voter_id=?",voter.getId());players.deleteById(voter.getId());
        }
    }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentDifferentVotersNominateTheSameCandidateOnlyOnce() throws Exception {
        var voter=player();var secondVoter=player();var target=player();
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var one=pool.submit(()->{gate.await();return awards.vote(voter.getId(),Category.STABILITY,target.getId(),0);});
            var two=pool.submit(()->{gate.await();return awards.vote(secondVoter.getId(),Category.STABILITY,target.getId(),0);});
            gate.countDown();one.get(10,TimeUnit.SECONDS);two.get(10,TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_award_suggestion WHERE candidate_id=? AND category='STABILITY'",
                    Long.class,target.getId())).isEqualTo(1);
        } finally {
            pool.shutdownNow();jdbc.update("DELETE FROM community_award_vote WHERE voter_id IN (?,?)",voter.getId(),secondVoter.getId());
            players.deleteById(voter.getId());players.deleteById(secondVoter.getId());players.deleteById(target.getId());
        }
    }
    private String choice(long id,long version) {return "{\"candidateId\":%d,\"version\":%d}".formatted(id,version);}
    private Owner owner(long id, OwnerRole role) {
        return Owner.builder().id(id).email("award-owner@example.test").role(role).build();
    }
    private void event() {
        jdbc.update("INSERT INTO owners_db(id,email,password,first_name,last_name,role,is_active) VALUES (?,?,?,?,?,?,?) ON CONFLICT(id) DO NOTHING",
                ORGANIZER, "awards-test-owner@example.test", "test-hash", "Awards", "Owner", "ORGANIZER", true);
        var club = clubs.saveAndFlush(Club.builder().nombre("Awards test " + UUID.randomUUID()).isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Awards linked game").clubId(club.getId())
                .ownerId(ORGANIZER).fechaInicio(LocalDate.now().plusDays(10)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(28).precio(new BigDecimal("40000"))
                .moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("test@example.test").build());
        jdbc.update("UPDATE tournaments_db SET id=? WHERE id=?", EVENT, event.getId());
    }
    private PlayerPadel player() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Awards").apellido("Test")
                .email(UUID.randomUUID()+"@example.test").passwordHash("test-hash").activo(true)
                .emailConfirmado(true).nivelJugador(Nivel.C9).preferredLocale("ru").build());
    }
}
