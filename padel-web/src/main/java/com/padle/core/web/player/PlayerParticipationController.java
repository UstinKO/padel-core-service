package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import com.padle.core.application.registration.PlayerParticipation.RequestSummary;
import com.padle.core.application.registration.PlayerParticipation.Review;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/players/me")
public class PlayerParticipationController {
    private final PlayerParticipationActions actions;

    public PlayerParticipationController(PlayerParticipationActions actions) {
        this.actions = actions;
    }

    @GetMapping("/participation")
    @PreAuthorize("hasRole('PLAYER')")
    public List<RequestSummary> requests(Authentication authentication) {
        return actions.requests(authentication);
    }

    @GetMapping("/participation/{id}")
    @PreAuthorize("hasRole('PLAYER')")
    public Review review(@PathVariable UUID id, Authentication authentication) {
        return actions.review(id, authentication);
    }

    @PostMapping("/participation/{id}")
    @PreAuthorize("hasRole('PLAYER')")
    public Review answer(@PathVariable UUID id, @Valid @RequestBody Answer answer, Authentication authentication) {
        return actions.answer(id, answer.decision(), authentication);
    }

    @PutMapping("/tournaments/{id}/replacement-search")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PLAYER')")
    public void replacementSearch(@PathVariable long id, @Valid @RequestBody ReplacementSearch search,
                                  Authentication authentication) {
        actions.setReplacementSearch(id, search.enabled(), authentication);
    }

    public record Answer(@NotNull Decision decision) {}

    public record ReplacementSearch(@NotNull Boolean enabled) {}
}
