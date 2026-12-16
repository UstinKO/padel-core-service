package com.padle.core.web.testtournament;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.testtournament.ManualTournamentRegistration;
import com.padle.core.application.testtournament.ManualTournamentRegistration.Failed;
import com.padle.core.application.testtournament.ManualTournamentRegistration.Player;
import com.padle.core.application.testtournament.ManualTournamentRegistration.Registered;
import com.padle.core.application.testtournament.ManualTournamentRegistration.Rejected;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/test/tournaments")
public class TestManualRegistrationController {
    private final ManualTournamentRegistration registration;
    private final TestRegistrationFeedback messages;
    private final PasswordEncoder passwordEncoder;

    public TestManualRegistrationController(ManualTournamentRegistration registration,
                                            TestRegistrationFeedback messages, PasswordEncoder passwordEncoder) {
        this.registration = registration;
        this.messages = messages;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping("/{tournamentId}/register-guest-pair")
    public ResponseEntity<ManualRegistrationResponse> registerGuestPair(
            @PathVariable long tournamentId, @RequestBody ManualPair request,
            @RequestHeader(value = "Idempotency-Key", required = false) @Nullable UUID requestKey) {
        if (request.player1() == null || request.player2() == null) {
            return rejected("invalid_pair");
        }
        return register(tournamentId, List.of(request.player1(), request.player2()), requestKey);
    }

    @PostMapping({"/{tournamentId}/register-pair", "/{tournamentId}/register-pair-with-players"})
    public ResponseEntity<ManualRegistrationResponse> registerPair(
            @PathVariable long tournamentId, @RequestBody SelectedPair request) {
        if (request.playerIds() == null || request.playerIds().size() != 2
                || request.playerIds().stream().anyMatch(id -> id == null || id <= 0)) {
            return rejected("invalid_pair");
        }
        return register(tournamentId, request.playerIds().stream().map(Player::existing).toList(), null);
    }

    @PostMapping("/{tournamentId}/register-guest-player")
    public ResponseEntity<ManualRegistrationResponse> registerGuestPlayer(
            @PathVariable long tournamentId, @RequestBody Player player,
            @RequestHeader(value = "Idempotency-Key", required = false) @Nullable UUID requestKey) {
        return register(tournamentId, List.of(player), requestKey);
    }

    private ResponseEntity<ManualRegistrationResponse> register(long tournamentId, List<Player> players,
                                                                @Nullable UUID requestKey) {
        var result = registration.register(tournamentId, players, requestKey,
                () -> passwordEncoder.encode(UUID.randomUUID().toString()));
        if (result instanceof Registered registered) {
            return ResponseEntity.ok(success(registered));
        }
        if (result instanceof Rejected rejected) {
            return rejected(rejected.reason().name().toLowerCase(Locale.ROOT));
        }
        return failed(tournamentId, (Failed) result);
    }

    private SuccessResponse success(Registered registered) {
        boolean doubles = registered.playerIds().size() == 2;
        long first = registered.playerIds().get(0);
        List<RegisteredPlayer> players = doubles ? registered.playerIds().stream()
                .map(id -> new RegisteredPlayer(id, registered.position())).toList() : null;
        return new SuccessResponse(true, messages.message("success"), registered.tournamentId(),
                registered.position(), TestTournamentStatsResponse.from(registered.stats()), doubles ? null : first,
                doubles ? first : null, doubles ? registered.playerIds().get(1) : null, players);
    }

    private ResponseEntity<ManualRegistrationResponse> rejected(String code) {
        return ResponseEntity.badRequest().body(new ErrorResponse(false, code, messages.message(code), null));
    }

    private ResponseEntity<ManualRegistrationResponse> failed(long tournamentId, Failed failure) {
        String requestId = messages.reportFailure(tournamentId, failure.cause(), failure.sqlState());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse(false, "technical", messages.message("technical"), requestId));
    }

    public record ManualPair(Player player1, Player player2) {}

    public record SelectedPair(List<Long> playerIds) {}

    public sealed interface ManualRegistrationResponse permits SuccessResponse, ErrorResponse {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SuccessResponse(boolean success, String message, long tournamentId, int position,
                                  TestTournamentStatsResponse tournamentStats, Long playerId, Long player1Id,
                                  Long player2Id, List<RegisteredPlayer> registeredPlayers)
            implements ManualRegistrationResponse {}

    public record RegisteredPlayer(long playerId, int position) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorResponse(boolean success, String code, String message, String requestId)
            implements ManualRegistrationResponse {}
}
