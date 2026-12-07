package com.padle.core.padelcoreservice.controller.test;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.testtournament.TestTournamentRosterReader;
import com.padle.core.application.testtournament.TestTournamentRosterReader.ReadFailure;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.service.TournamentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/test/tournaments")
@RequiredArgsConstructor
public class TestTournamentRosterController {
    private final TournamentService tournamentService;
    private final TestTournamentRosterReader rosterReader;

    @GetMapping("/{tournamentId}/players")
    public ResponseEntity<RosterResponse> getTournamentPlayers(@PathVariable Long tournamentId) {
        boolean doubles = tournamentService.getTournamentDtoById(tournamentId)
                .map(TournamentDto::getModalidad)
                .filter(Modalidad.DOBLES::equals)
                .isPresent();
        try {
            var byWaitlist = rosterReader.activePlayers(tournamentId).stream()
                    .map(PlayerResponse::from)
                    .collect(Collectors.partitioningBy(player -> RegistrationStatus.WAITLIST.name().equals(player.status())));
            var main = byWaitlist.get(false);
            var waitlist = byWaitlist.get(true);
            var pairs = doubles ? main.stream().filter(player -> player.position() != null)
                    .collect(Collectors.groupingBy(PlayerResponse::position)) : Map.<Integer, List<PlayerResponse>>of();
            log.info("Найдено игроков: основная группа {}, резерв {}", main.size(), waitlist.size());
            return ResponseEntity.ok(new RosterSuccess(true, main, waitlist, pairs, main.size(), waitlist.size(),
                    main.size() + waitlist.size(), doubles));
        } catch (ReadFailure failure) {
            log.error("Ошибка при получении игроков турнира", failure);
            return ResponseEntity.internalServerError().body(new Failure(false, "Ошибка: " + failure.getMessage()));
        }
    }

    @GetMapping("/debug/registrations/{tournamentId}")
    public DebugResponse debugRegistrations(@PathVariable Long tournamentId) {
        try {
            var registrations = rosterReader.registrationsForDiagnostics(tournamentId).stream()
                    .map(RegistrationResponse::from)
                    .toList();
            return new DebugSuccess(true, registrations, registrations.size());
        } catch (ReadFailure failure) {
            log.error("Ошибка при отладке регистраций", failure);
            return new Failure(false, failure.getMessage());
        }
    }

    sealed interface RosterResponse permits RosterSuccess, Failure {}
    sealed interface DebugResponse permits DebugSuccess, Failure {}

    record RosterSuccess(boolean success, List<PlayerResponse> mainPlayers, List<PlayerResponse> waitlistPlayers,
                         @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<Integer, List<PlayerResponse>> pairs,
                         int mainCount, int waitlistCount, int totalCount,
                         @JsonProperty("isDoubles") boolean doubles) implements RosterResponse {}

    record DebugSuccess(boolean success, List<RegistrationResponse> registrations, int count) implements DebugResponse {}

    record Failure(boolean success, String message) implements RosterResponse, DebugResponse {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record PlayerResponse(long id, String name, String email, String phone, Integer position, String status,
                          Integer waitlistPosition, Date registrationDate,
                          @JsonProperty("isDoubleRegistration") boolean doubleRegistration) {
        static PlayerResponse from(TestTournamentRosterReader.Player player) {
            return new PlayerResponse(player.id(), player.name(), player.email(), player.phone(), player.position(),
                    player.status(), player.waitlistPosition(), Date.from(player.registrationDate()),
                    player.doubleRegistration());
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record RegistrationResponse(long id, @JsonProperty("player_id") long playerId,
                                @JsonProperty("player_name") String playerName, String status, Integer position,
                                @JsonProperty("waitlist_position") Integer waitlistPosition,
                                @JsonProperty("registration_date") Date registrationDate) {
        static RegistrationResponse from(TestTournamentRosterReader.Registration registration) {
            return new RegistrationResponse(registration.id(), registration.playerId(), registration.playerName(),
                    registration.status(), registration.position(), registration.waitlistPosition(),
                    Date.from(registration.registrationDate()));
        }
    }
}
