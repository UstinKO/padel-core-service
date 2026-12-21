package com.padle.core.web.player;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/tournaments/double/{tournamentId}")
@RequiredArgsConstructor
public class PairTermsController {
    private final PairTermsActions pairTerms;
    private final ParticipationPlayerAccess players;

    public record Confirmation(@NotBlank @Size(max = 36) String token) {}

    @GetMapping("/pair-terms")
    public ResponseEntity<PairTermsActions.Offer> offer(@PathVariable Long tournamentId,
                                                       @AuthenticationPrincipal Object principal) {
        return pairTerms.offer(tournamentId, players.requirePlayerId(principal))
                .map(offer -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(offer))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @GetMapping("/my-pair-terms")
    public ResponseEntity<PairTermsActions.BookingTerms> bookingTerms(@PathVariable Long tournamentId,
                                                                      @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(pairTerms.bookingTerms(tournamentId, players.requirePlayerId(principal)));
    }

    @PostMapping("/my-pair-terms")
    public PairTermsActions.BookingTerms accept(@PathVariable Long tournamentId,
                                                @AuthenticationPrincipal Object principal,
                                                @Valid @RequestBody Confirmation request) {
        return pairTerms.accept(tournamentId, players.requirePlayerId(principal), request.token());
    }

    @GetMapping("/pair-cancellation")
    public ResponseEntity<PairTermsActions.Cancellation> cancellation(@PathVariable Long tournamentId,
                                                                      @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(pairTerms.cancellation(tournamentId, players.requirePlayerId(principal)));
    }

    @PostMapping("/pair-cancellation")
    public PairTermsActions.Cancellation cancel(@PathVariable Long tournamentId,
                                               @AuthenticationPrincipal Object principal,
                                               @Valid @RequestBody Confirmation request) {
        return pairTerms.cancel(tournamentId, players.requirePlayerId(principal), request.token());
    }

    public record Replacement(
            @NotBlank @Size(max = 100) String nombre,
            @NotBlank @Size(max = 100) String apellido,
            @Pattern(regexp = "(?=(?:[^0-9]*[0-9]){8})[+]?[0-9 ()-]{8,19}") String telefono,
            @Positive Long existingUserId) {}

    @PostMapping("/replace-self")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replaceSelf(@PathVariable Long tournamentId, @AuthenticationPrincipal Object principal,
                            @Valid @RequestBody Replacement replacement) {
        long playerId = players.requirePlayerId(principal);
        pairTerms.replaceSelf(tournamentId, playerId, candidate(replacement));
    }

    public record PartnerReplacement(@NotNull @Positive Long currentPartnerId,
                                     @NotNull @Valid Replacement replacement) {}

    @PostMapping("/replace-partner")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replacePartner(@PathVariable Long tournamentId, @AuthenticationPrincipal Object principal,
                               @Valid @RequestBody PartnerReplacement request) {
        long playerId = players.requirePlayerId(principal);
        pairTerms.replacePartner(tournamentId, playerId, request.currentPartnerId(), candidate(request.replacement()));
    }

    private PairTermsActions.Candidate candidate(Replacement replacement) {
        if (replacement.existingUserId() == null && replacement.telefono() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PAIR_REPLACEMENT_CONTACT_REQUIRED");
        }
        return new PairTermsActions.Candidate(replacement.nombre().strip(), replacement.apellido().strip(),
                replacement.telefono(), replacement.existingUserId());
    }
}
