package com.padle.core.padelcoreservice.controller;

import com.padle.core.application.community.AwardService;
import com.padle.core.application.community.AwardModels.PublicBallot;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequiredArgsConstructor
public class AwardPageController {
    private final AwardService awards;
    private final TournamentAccessService access;
    @ModelAttribute public void protect(HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store, no-transform");
        response.setHeader("Referrer-Policy","no-referrer");
        response.setHeader("X-Robots-Tag","noindex, nofollow");
        response.setHeader("Content-Security-Policy","default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self' data:; img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
    }
    @GetMapping("/community/awards/2026")
    public String page(Model model,Locale locale) {
        model.addAttribute("awardCandidates",awards.publicBallots().stream()
                .collect(Collectors.toMap(ballot -> ballot.category().name(),PublicBallot::suggestions)));
        model.addAttribute("returnPath","/community/awards/2026?lang="+locale.getLanguage());
        model.addAttribute("votingDeadline",Optional.ofNullable(awards.settings().closesAt())
                .map(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("America/Argentina/Buenos_Aires"))::format)
                .orElse(""));
        return "community/awards";
    }
    @GetMapping("/admin/community/awards")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public String admin(@AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner,awards.settings().tournamentId());
        return "community/awards-admin";
    }
}
