package com.padle.core.web.community;

import com.padle.core.application.community.*;
import com.padle.core.application.community.AwardModels.*;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/community/awards")
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
@RequiredArgsConstructor
public class AwardAdminController {
    private final AwardService awards;
    private final CommunityAccess access;
    public record Admission(boolean voter,boolean candidate) {}
    @ModelAttribute public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control","no-store"); }
    private void check(Object principal) { access.assertCanManageTournament(principal,awards.settings().tournamentId()); }
    @GetMapping("/results")
    public Results results(@AuthenticationPrincipal Object principal) {
        check(principal);
        return awards.results();
    }
    @GetMapping("/results/{category}/votes")
    public VoteBreakdown votes(@AuthenticationPrincipal Object principal, @PathVariable Category category) {
        check(principal);
        return awards.voteBreakdown(category);
    }
    @GetMapping("/eligibility") public List<Eligibility> eligibility(@AuthenticationPrincipal Object principal) {
        check(principal);return awards.eligibility();
    }
    @PutMapping("/eligibility/{playerId}") public void eligibility(@AuthenticationPrincipal Object principal,@PathVariable long playerId,@RequestBody Admission input) {
        long organizerId = access.organizerId(principal, awards.settings().tournamentId());
        awards.eligibility(playerId, input.voter(), input.candidate(), organizerId);
    }
    @GetMapping("/proposals") public List<Proposal> proposals(@AuthenticationPrincipal Object principal) {
        check(principal);return awards.proposals();
    }
}
