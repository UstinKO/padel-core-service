package com.padle.core.web.admin;

import com.padle.core.web.admin.AdditionalPointsActions.Change;
import com.padle.core.web.admin.AdditionalPointsActions.Editor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping({"/admin/tournaments/{tournamentId}/additional-points",
        "/admin/tournaments/{tournamentId}/{mode:finished-results}/additional-points"})
public class AdditionalPointsController {
    private final AdditionalPointsActions points;

    public AdditionalPointsController(AdditionalPointsActions points) {
        this.points = points;
    }

    @GetMapping
    public Editor editor(@PathVariable Long tournamentId, @PathVariable(required = false) String mode,
                         Authentication authentication) {
        return points.editor(tournamentId, mode != null, authentication);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@PathVariable Long tournamentId, @PathVariable(required = false) String mode,
                    @RequestHeader("Idempotency-Key") UUID requestKey, @RequestParam long expectedConductVersion,
                    @RequestParam long playerId, @RequestParam int roundNumber, @RequestParam int delta,
                    @RequestParam(defaultValue = "") String note, Authentication authentication) {
        points.add(tournamentId, mode != null, new Change(playerId, roundNumber, delta, note), authentication);
    }

    @PostMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@PathVariable Long tournamentId, @PathVariable(required = false) String mode, @PathVariable UUID id,
                     @RequestHeader("Idempotency-Key") UUID requestKey, @RequestParam long expectedConductVersion,
                     @RequestParam long playerId, @RequestParam int roundNumber, @RequestParam int delta,
                     @RequestParam(defaultValue = "") String note, Authentication authentication) {
        points.edit(tournamentId, mode != null, id, new Change(playerId, roundNumber, delta, note), authentication);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable Long tournamentId, @PathVariable(required = false) String mode, @PathVariable UUID id,
                       @RequestHeader("Idempotency-Key") UUID requestKey, @RequestParam long expectedConductVersion,
                       Authentication authentication) {
        points.cancel(tournamentId, mode != null, id, authentication);
    }
}
