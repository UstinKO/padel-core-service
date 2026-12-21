package com.padle.core.web.community;

import com.padle.core.application.community.*;
import com.padle.core.application.community.AwardModels.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/players/me/awards")
@PreAuthorize("hasRole('PLAYER')")
@RequiredArgsConstructor
public class AwardController {
    private final AwardService awards;
    private final CommunityAccess access;
    public record Choice(@Positive Long candidateId,@Min(0) long version,@Size(max=100) String guestCandidateKey) {}
    public record Suggestion(@NotBlank @Size(max=1500) String text) {}
    public record Receipt(long id) {}
    @ModelAttribute public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control","no-store"); }
    @GetMapping public Overview overview(Authentication auth) { return awards.overview(access.playerId(auth)); }
    @GetMapping("/{category}/candidates") public List<Candidate> search(Authentication auth,@PathVariable Category category,@RequestParam String q) {
        return awards.search(access.playerId(auth),category,q);
    }
    @PutMapping("/{category}") public Vote vote(Authentication auth,@PathVariable Category category,@Valid @RequestBody Choice input) {
        return awards.vote(access.playerId(auth),category,input.candidateId(),input.guestCandidateKey(),input.version());
    }
    @PostMapping("/proposals") public Receipt propose(Authentication auth,@Valid @RequestBody Suggestion input) {
        return new Receipt(awards.propose(access.playerId(auth),input.text()));
    }
}
