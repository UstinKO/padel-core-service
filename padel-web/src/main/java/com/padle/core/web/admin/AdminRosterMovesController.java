package com.padle.core.web.admin;

import com.padle.core.web.admin.AdminRosterMoves.Destination;
import com.padle.core.web.admin.AdminRosterMoves.Result;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
@RequestMapping("/admin/tournaments/{tournamentId}")
public class AdminRosterMovesController {
    private final AdminRosterMoves roster;

    public AdminRosterMovesController(AdminRosterMoves roster) {
        this.roster = roster;
    }

    @PostMapping("/move-to-waitlist/{playerId}")
    public Result moveToWaitlist(@PathVariable long tournamentId, @PathVariable long playerId,
                                 Authentication authentication) {
        return roster.move(tournamentId, playerId, Destination.WAITLIST, authentication);
    }

    @PostMapping("/move-to-main/{playerId}")
    public Result moveToMain(@PathVariable long tournamentId, @PathVariable long playerId,
                             Authentication authentication) {
        return roster.move(tournamentId, playerId, Destination.MAIN, authentication);
    }

    @PostMapping("/pair-solo")
    public Result pairSoloPlayers(@PathVariable long tournamentId, @RequestParam long regId1,
                                  @RequestParam long regId2, Authentication authentication, Locale locale) {
        return roster.pair(tournamentId, regId1, regId2, authentication, locale);
    }
}
