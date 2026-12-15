package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class TelevisionFixtures {
    private final TournamentRepository events;
    private final PlayerRepository players;
    private final TeamPlayoffService service;

    Tournament qualification(Owner owner, int count) {
        var event = empty(owner);
        IntStream.rangeClosed(1, count).forEach(number -> {
            var request = new TeamPlayoffAddTeamRequest();
            request.setPlayer1Id(player(number, "A").getId());
            request.setPlayer2Id(player(number, "B").getId());
            request.setHasPaid(true);
            request.setAttended(true);
            request.setRegistrationSource("ADMIN_MANUAL");
            service.addTeam(event.getId(), request);
        });
        service.initQualification(event.getId(), 5);
        return event;
    }

    Tournament playoff(Owner owner, int count) {
        var event = qualification(owner, count);
        var teams = service.getTeams(event.getId());
        for (int[] pair : qualificationPairs(count)) {
            var match = service.createQualificationMatch(event.getId(), teams.get(pair[0]).getId(),
                    teams.get(pair[1]).getId(), 1);
            service.submitQualResult(match.getId(), 6, 4);
        }
        service.initPlayoff(event.getId());
        return event;
    }

    Tournament empty(Owner owner) {
        return events.saveAndFlush(Tournament.builder().nombre("TV QA C6 — учебный турнир")
                .clubId(owner.getClubIds().iterator().next()).ownerId(owner.getId())
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES)
                .generoFormato(GenderFormat.MASCULINO).categoriaNivel(Nivel.C6)
                .testTournament(true).cupoMax(32).precio(BigDecimal.ZERO).moneda("ARS")
                .isActive(true).estado(TournamentStatus.CERRADO)
                .fechaInicio(LocalDate.now()).horaInicio(LocalTime.NOON)
                .timeZone("America/Argentina/Buenos_Aires").contactoOrganizador("private-tv@example.test").build());
    }

    private List<int[]> qualificationPairs(int count) {
        if (count % 2 == 1) {
            return IntStream.range(0, count).mapToObj(i -> new int[]{i, (i + 1) % count}).toList();
        }
        if (count == 12) {
            return List.of(new int[]{0,1}, new int[]{2,3}, new int[]{4,5}, new int[]{6,7}, new int[]{8,9},
                    new int[]{10,11}, new int[]{1,3}, new int[]{5,7}, new int[]{0,2}, new int[]{4,6},
                    new int[]{8,10}, new int[]{9,11});
        }
        return Stream.concat(
                IntStream.range(0, count / 2).mapToObj(i -> new int[]{i * 2, i * 2 + 1}),
                IntStream.range(0, count / 4).boxed().flatMap(i ->
                        Stream.of(new int[]{i * 4, i * 4 + 2}, new int[]{i * 4 + 1, i * 4 + 3})))
                .toList();
    }

    private PlayerPadel player(int number, String side) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("TV Pareja " + number)
                .apellido("Игрок с длинной фамилией " + side).email(UUID.randomUUID() + "@example.test")
                .passwordHash("!no-login-tv-fixture").activo(true).emailConfirmado(true)
                .nivelJugador(Nivel.C6).preferredLocale("ru").build());
    }
}
