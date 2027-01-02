package com.padle.core.padelcoreservice.results;

import com.padle.core.application.publication.TournamentSocialDraftSource;
import com.padle.core.application.publication.TournamentSocialDraftSource.PlayoffFinal;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties={"spring.mail.username=test@example.test","spring.mail.password=test","recaptcha.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test","spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test","recaptcha.secret-key=test","app.scheduling.enabled=false","telegram.enabled=false",
        "telegram.players.automatic-enabled=false","app.analytics.meta.enabled=false","app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class TournamentSocialDraftSourceIntegrationTest {
    @Autowired TournamentSocialDraftSource source;
    @Autowired ResultExportFixtures fixtures;
    @Autowired JdbcTemplate jdbc;

    @Test
    void readsGuestPartnerFromTeamAndRejectsAnAmbiguousFinal() {
        var owner = fixtures.account(OwnerRole.ORGANIZER, "local-test");
        long id = fixtures.sample("PLAYOFF", owner).event().getId();
        jdbc.update("UPDATE americano_teams_db SET player2_name = 'Pareja Invitada' WHERE tournament_id = ?", id);
        jdbc.update("""
                UPDATE americano_matches_db SET team2_player2_id = NULL
                WHERE tournament_id = ? AND playoff_stage = 'FINAL'
                """, id);
        assertThat(source.findCompletedFinal(id)).contains(new PlayoffFinal(4, 6, "Jugador 1 Ejemplo",
                "Jugador 2 Ejemplo", "Jugador 3 Ejemplo", "Pareja Invitada"));

        jdbc.update("""
                UPDATE americano_matches_db SET playoff_stage = 'FINAL', status = 'PENDING'
                WHERE tournament_id = ? AND playoff_stage = 'QUARTER_FINAL'
                """, id);
        assertThat(source.findCompletedFinal(id)).isPresent();
        jdbc.update("UPDATE americano_rounds_db SET phase = 'PLAYOFF' WHERE tournament_id = ? AND phase = 'QUALIFICATION'", id);
        assertThat(source.findCompletedFinal(id)).isEmpty();
    }

    @Test
    void readsOnlyAnInactiveFinishedKingAndPreservesMissingAmericanoOrder() {
        var owner = fixtures.account(OwnerRole.ORGANIZER, "local-test");
        long id = fixtures.sample("KING", owner).event().getId();
        assertThat(source.findFinishedKingRun(id)).isPresent();
        jdbc.update("UPDATE tournament_king_of_court_db SET is_active = true WHERE tournament_id = ?", id);
        Long newer = jdbc.queryForObject("""
                INSERT INTO tournament_king_of_court_db(tournament_id, is_active, is_finished)
                VALUES (?, false, true) RETURNING id
                """, Long.class, id);
        assertThat(source.findFinishedKingRun(id)).isEmpty();
        jdbc.update("UPDATE tournament_king_of_court_db SET is_active = false WHERE tournament_id = ?", id);
        assertThat(source.findFinishedKingRun(id)).contains(newer);

        assertThat(source.findAmericanoOrder(id)).contains(AmericanoFinalOrder.WINS_ASC);
        jdbc.update("UPDATE tournaments_db SET americano_final_order = NULL WHERE id = ?", id);
        assertThat(source.findAmericanoOrder(id)).isEmpty();
    }
}
