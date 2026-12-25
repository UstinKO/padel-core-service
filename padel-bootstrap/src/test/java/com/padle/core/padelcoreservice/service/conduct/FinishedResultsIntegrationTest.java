package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.americano.*;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.padelcoreservice.dto.americano.AmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.persistence.clubs.*;
import com.padle.core.persistence.conduct.americano.*;
import com.padle.core.persistence.identity.*;
import com.padle.core.persistence.tournament.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Transactional
class FinishedResultsIntegrationTest {
    @DynamicPropertySource
    static void isolatedValues(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.username", () -> UUID.randomUUID() + "@example.com");
        for (String key : List.of("spring.mail.password",
                "spring.security.oauth2.client.registration.google.client-id",
                "spring.security.oauth2.client.registration.google.client-secret",
                "recaptcha.site-key", "recaptcha.secret-key")) {
            registry.add(key, () -> UUID.randomUUID().toString());
        }
    }
    @Autowired FinishedResultsService service;
    @Autowired KingOfCourtService king;
    @Autowired AmericanoService individual;
    @Autowired TeamAmericanoService circle;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired TournamentConductHistory history;
    @Autowired TournamentRepository tournaments;
    @Autowired ClubRepository clubs;
    @Autowired PlayerRepository players;
    @Autowired AmericanoTeamRepository teams;
    @Autowired AmericanoRoundRepository rounds;
    @Autowired AmericanoMatchRepository matches;
    @MockitoBean SimpMessagingTemplate broker;
    private final Owner owner = Owner.builder().id(90001L).firstName("QA").role(OwnerRole.SUPER_ADMIN).build();

    @Test void repairsExistingPartialPlayoffWithoutOpeningTournamentAndKeepsBaseline() {
        var tournament = event();
        var teamList = IntStream.rangeClosed(1,11).mapToObj(i -> team(tournament,i)).toList();
        var rows = new ArrayList<Change>();
        rows.add(match(tournament,teamList,0,7,5,2,6)); rows.add(match(tournament,teamList,0,11,3,6,4));
        rows.add(match(tournament,teamList,0,4,6,5,6));
        rows.add(match(tournament,teamList,1,1,11,6,4)); rows.add(match(tournament,teamList,1,8,5,6,4));
        rows.add(match(tournament,teamList,1,10,6,6,3)); rows.add(match(tournament,teamList,1,2,9,6,3));
        rows.add(match(tournament,teamList,2,1,2,6,2)); rows.add(match(tournament,teamList,2,8,10,6,3));
        rows.add(match(tournament,teamList,3,1,8,6,3));
        var editor = service.editor(tournament.getId(),owner);
        assertThat(editor.version()).isZero();
        service.save(tournament.getId(),new Correction(editor.version(),true,rows),owner);
        assertThat(tournaments.findById(tournament.getId()).orElseThrow().getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
        assertThat(teams.findById(teamList.get(0).getId()).orElseThrow().getCurrentPosition()).isEqualTo(1);
        assertThat(teams.findById(teamList.get(7).getId()).orElseThrow().getCurrentPosition()).isEqualTo(2);
        assertThat(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournament.getId())).allMatch(AmericanoMatch::isCompleted);
        assertThat(history.list(tournament.getId(),owner)).extracting(v -> v.action())
                .contains(ConductAction.BASELINE,ConductAction.CHECKPOINT_FINISHED_RESULTS,ConductAction.FINISHED_RESULTS);
        var saved = service.editor(tournament.getId(),owner);
        assertThat(saved.matches()).filteredOn(m -> m.stage().equals("FINAL")).singleElement().satisfies(m -> {
            assertThat(m.firstScore()).isEqualTo(6); assertThat(m.secondScore()).isEqualTo(3);
        });
    }

    @Test void rejectsStaleVersionWithoutCreatingHistory() {
        var tournament = event(); var a=team(tournament,1); var b=team(tournament,2);
        var change=match(tournament,List.of(a,b),3,1,2,6,3);
        assertThatThrownBy(() -> service.save(tournament.getId(),new Correction(99,true,List.of(change)),owner))
                .hasMessage("conduct.history.stale");
        assertThat(history.list(tournament.getId(),owner)).isEmpty();
        assertThat(matches.findById(change.id()).orElseThrow().isCompleted()).isFalse();
    }

    @Test void deniesOtherOrganizerAndCancelledTournament() {
        var tournament=event();
        var other=Owner.builder().id(90002L).role(OwnerRole.ORGANIZER).build();
        assertThatThrownBy(() -> service.editor(tournament.getId(),other)).isInstanceOf(AccessDeniedException.class);
        tournament.setEstado(TournamentStatus.CANCELADO); tournaments.save(tournament);
        assertThatThrownBy(() -> service.editor(tournament.getId(),owner)).hasMessage("finished.results.unavailable");
    }

    @Test void correctsKingScoreWithoutChangingWinnerOrFinishedFlags() {
        var tournament=event(); tournament.setTipo(TournamentType.KING_OF_COURT);
        tournament.setModalidad(Modalidad.INDIVIDUAL); tournament.setEstado(TournamentStatus.CERRADO);
        registerFour(tournament);
        long kingId=king.initializeTournament(owner,tournament.getId(),1,0).getId();
        var state=king.getCurrentState(kingId); var court=state.getCourts().get(0);
        var winners=court.getTeams().get(0).getPlayers().stream().map(p -> p.getId()).toList();
        var losers=court.getTeams().get(1).getPlayers().stream().map(p -> p.getId()).toList();
        king.saveMatchResult(state.getCurrentRoundId(),1,winners,losers,12,9,true);
        king.finishTournament(kingId); tournament.setEstado(TournamentStatus.FINALIZADO);
        var editor=service.editor(tournament.getId(),owner); var row=editor.matches().get(0);
        service.save(tournament.getId(),new Correction(editor.version(),true,
                List.of(new Change(row.id(),null,null,14,7))),owner);
        assertThat(king.getCurrentState(kingId).getIsFinished()).isTrue();
        assertThat(king.getCurrentState(kingId).getCourts().get(0).getResult().getWinners()).containsExactlyElementsOf(winners);
        assertThat(service.editor(tournament.getId(),owner).matches().get(0).firstScore()).isEqualTo(14);
    }

    @Test void correctsIndividualScoreAndLeavesUnplayedRoundsEmpty() {
        var tournament=event(); tournament.setTipo(TournamentType.AMERICANO);
        tournament.setModalidad(Modalidad.INDIVIDUAL); tournament.setEstado(TournamentStatus.CERRADO);
        registerFour(tournament);
        individual.initializeAmericanoTournament(tournament.getId(),
                AmericanoConfigDto.builder().courts(1).totalRounds(2).pointsPerMatch(21).build(),owner);
        var match=individual.getMatches(tournament.getId()).get(0);
        individual.submitMatchResult(new AmericanoMatchResultDto(match.getId(),12,9),owner);
        var completedAt = matches.findById(match.getId()).orElseThrow().getCompletedAt();
        assertThat(completedAt).isNotNull();
        tournament.setEstado(TournamentStatus.FINALIZADO);
        var editor=service.editor(tournament.getId(),owner);
        var changes=editor.matches().stream().map(row -> new Change(row.id(),row.firstTeamId(),row.secondTeamId(),
                row.id()==match.getId() ? Integer.valueOf(14) : row.firstScore(),
                row.id()==match.getId() ? Integer.valueOf(7) : row.secondScore())).toList();
        service.save(tournament.getId(),new Correction(editor.version(),true,changes),owner);
        assertThat(service.editor(tournament.getId(),owner).matches()).anySatisfy(row -> assertThat(row.firstScore()).isNull());
        assertThat(individual.getMatch(match.getId()).getTeam1Score()).isEqualTo(14);
        assertThat(matches.findById(match.getId()).orElseThrow().getCompletedAt()).isEqualTo(completedAt);
        assertThat(tournament.getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
    }

    @Test void correctsRoundRobinAndRecomputesFinalPositions() {
        var tournament=event(); tournament.setEstado(TournamentStatus.CERRADO);
        for (int i=0;i<2;i++) {
            var team=team(tournament,i+1);
            var other=players.save(PlayerPadel.builder().nombre("QA partner").apellido("Circle")
                    .email(UUID.randomUUID()+"@example.com").passwordHash(UUID.randomUUID().toString()).activo(true)
                    .emailConfirmado(true).oauth2User(false).preferredLocale("es").nivelJugador(Nivel.C8).build());
            registrations.save(TournamentRegistration.builder().tournament(tournament).player(team.getPlayer1())
                    .partner(other).status(RegistrationStatus.CONFIRMED).isDoubleRegistration(true)
                    .mainPlayerId(team.getPlayer1().getId()).position(i+1).build());
        }
        teams.deleteAll(teams.findByTournamentId(tournament.getId())); teams.flush();
        var config=new TeamAmericanoConfigDto(); config.setCourts(1); config.setPointsPerMatch(21);
        circle.initialize(tournament.getId(),config);
        var match=individual.getMatches(tournament.getId()).get(0); circle.submitMatchResult(match.getId(),13,8);
        var completedAt = matches.findById(match.getId()).orElseThrow().getCompletedAt();
        assertThat(completedAt).isNotNull();
        tournament.setEstado(TournamentStatus.FINALIZADO);
        var editor=service.editor(tournament.getId(),owner); var row=editor.matches().get(0);
        service.save(tournament.getId(),new Correction(editor.version(),true,
                List.of(new Change(row.id(),row.firstTeamId(),row.secondTeamId(),5,16))),owner);
        assertThat(service.editor(tournament.getId(),owner).matches().get(0).firstScore()).isEqualTo(5);
        assertThat(matches.findById(match.getId()).orElseThrow().getCompletedAt()).isEqualTo(completedAt);
        assertThat(tournament.getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
    }

    private void registerFour(Tournament event) {
        for (int i=0;i<4;i++) {
            var player=players.save(PlayerPadel.builder().nombre("QA individual").apellido("Player")
                    .email(UUID.randomUUID()+"@example.com").passwordHash(UUID.randomUUID().toString()).activo(true)
                    .emailConfirmado(true).oauth2User(false).preferredLocale("es").nivelJugador(Nivel.C8).build());
            var registration=registrations.save(TournamentRegistration.builder().tournament(event).player(player)
                    .status(RegistrationStatus.CONFIRMED).position(i+1).build());
            event.getRegistrations().add(registration);
        }
        registrations.flush();
    }

    private Tournament event() {
        var club=clubs.save(Club.builder().nombre("Finished QA "+UUID.randomUUID()).isActive(true).build());
        return tournaments.save(Tournament.builder().clubId(club.getId()).nombre("Finished results QA")
                .fechaInicio(LocalDate.now().minusDays(2)).horaInicio(LocalTime.NOON).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.C8).tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES)
                .cupoMax(16).precio(BigDecimal.ZERO).estado(TournamentStatus.FINALIZADO)
                .contactoOrganizador("qa@example.com").isActive(true).build());
    }
    private AmericanoTeam team(Tournament event,int number) {
        var player=players.save(PlayerPadel.builder().nombre("QA "+number).apellido("Player")
                .email(UUID.randomUUID()+"@example.com").passwordHash(UUID.randomUUID().toString()).activo(true)
                .emailConfirmado(true).oauth2User(false).preferredLocale("es").nivelJugador(Nivel.C8).build());
        return teams.save(AmericanoTeam.builder().tournament(event).player1(player).player2Name("Partner "+number)
                .teamNumber(number).build());
    }
    private Change match(Tournament event,List<AmericanoTeam> teamList,int stage,int a,int b,int x,int y) {
        var round=rounds.findByTournamentIdOrderByRoundNumberAsc(event.getId()).stream()
                .filter(r -> r.getRoundNumber() == stage + 1).findFirst().orElseGet(() ->
                        rounds.save(AmericanoRound.builder().tournament(event).roundNumber(stage+1).pointsPerMatch(1)
                                .isDoubles(true).courts(5).phase(TournamentPhase.PLAYOFF).build()));
        var match=matches.save(AmericanoMatch.builder().tournament(event).round(round).matchNumber(matches.findByRoundId(round.getId()).size()+1).isDoubles(true)
                .team1Id(teamList.get(a-1).getId()).team2Id(teamList.get(b-1).getId())
                .playoffStage(PlayoffStage.values()[stage]).build());
        return new Change(match.getId(),teamList.get(a-1).getId(),teamList.get(b-1).getId(),x,y);
    }
}
