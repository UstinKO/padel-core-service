package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.community.*;
import com.padle.core.application.community.AwardModels.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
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
    private final TournamentAccessService access;
    public record Admission(boolean voter,boolean candidate) {}
    @ModelAttribute public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control","no-store"); }
    private void check(Owner owner) { access.assertCanManageTournament(owner,awards.settings().tournamentId()); }
    @GetMapping("/results")
    public Results results(@AuthenticationPrincipal Owner owner) {
        check(owner);
        return awards.results();
    }
    @GetMapping("/results/{category}/votes")
    public VoteBreakdown votes(@AuthenticationPrincipal Owner owner, @PathVariable Category category) {
        check(owner);
        return awards.voteBreakdown(category);
    }
    @GetMapping("/eligibility") public List<Eligibility> eligibility(@AuthenticationPrincipal Owner owner) {
        check(owner);return awards.eligibility();
    }
    @PutMapping("/eligibility/{playerId}") public void eligibility(@AuthenticationPrincipal Owner owner,@PathVariable long playerId,@RequestBody Admission input) {
        check(owner);awards.eligibility(playerId,input.voter(),input.candidate(),owner.getId());
    }
    @GetMapping("/proposals") public List<Proposal> proposals(@AuthenticationPrincipal Owner owner) {
        check(owner);return awards.proposals();
    }
}
