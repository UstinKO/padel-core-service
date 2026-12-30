package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.padelcoreservice.controller.league.LeagueService.Actor;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Cancellation;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Correction;
import com.padle.core.padelcoreservice.controller.league.LeagueService.HistoryGame;
import com.padle.core.padelcoreservice.controller.league.LeagueService.NewPlayer;
import com.padle.core.padelcoreservice.controller.league.LeagueService.PlayerUpdate;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Response;
import com.padle.core.padelcoreservice.controller.league.LeagueService.RosterAccess;
import com.padle.core.padelcoreservice.controller.league.LeagueService.ScorekeeperAccount;
import com.padle.core.padelcoreservice.controller.league.LeagueService.View;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
public class LeagueController {
    private final LeagueService league;

    public LeagueController(LeagueService league) {
        this.league = league;
    }

    @GetMapping("/api/league")
    public ResponseEntity<View> view(Authentication user, @RequestParam(defaultValue = "0") int offset,
                                     @RequestParam(required = false) Instant from,
                                     @RequestParam(required = false) Instant until) {
        return view(league, actor(user), offset, from, until);
    }

    static ResponseEntity<View> view(LeagueService league, Actor actor, int offset, Instant from, Instant until) {
        if (offset < 0 || (from != null && until != null && !from.isBefore(until))) {
            throw new Rejected("date");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.view(actor, offset, from, until));
    }

    @PostMapping("/api/league/days")
    public ResponseEntity<List<HistoryGame>> publish(Authentication user, @RequestBody Publication publication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.publish(actor(user), publication));
    }

    @PostMapping(path = "/api/league/days/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<HistoryGame>> publishWithPhoto(Authentication user,
            @RequestPart Publication publication, @RequestPart MultipartFile photo,
            @RequestPart(required = false) String caption) {
        var author = actor(user);
        if (author.id() == null && !author.admin()) throw new Rejected("forbidden");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(league.publish(author, publication, LeaguePublicationPhoto.read(photo, caption)));
    }

    @PostMapping("/api/league/games/{id}/review")
    public ResponseEntity<Void> review(Authentication user, @PathVariable String id, @RequestBody Response response) {
        league.review(actor(user), id, response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/games/{id}/correction")
    public ResponseEntity<Void> correct(Authentication user, @PathVariable String id, @RequestBody Correction correction) {
        league.correct(actor(user), id, correction);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/games/{id}/void")
    public ResponseEntity<Void> voidResult(Authentication user, @PathVariable String id, @RequestBody Cancellation request) {
        league.voidResult(actor(user), id, request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/league/roster-access")
    public ResponseEntity<RosterAccess> rosterAccess(Authentication user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.rosterAccess(actor(user)));
    }

    @GetMapping("/api/league/roster-access/search")
    public ResponseEntity<List<ScorekeeperAccount>> rosterCandidates(Authentication user, @RequestParam String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.rosterCandidates(actor(user), query));
    }

    @PostMapping("/api/league/roster-access")
    public ResponseEntity<Void> setRosterDelegate(Authentication user, @RequestBody RosterDelegation request) {
        league.setRosterDelegate(actor(user), request.accountId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/players")
    public ResponseEntity<Void> addPlayer(Authentication user, @RequestBody NewPlayer request) {
        league.addPlayer(actor(user), request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/players/{ref}/roster")
    public ResponseEntity<Void> updatePlayer(Authentication user, @PathVariable String ref, @RequestBody PlayerUpdate request) {
        league.updatePlayer(actor(user), ref, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/players/{ref}/account")
    public ResponseEntity<Void> link(Authentication user, @PathVariable String ref, @RequestBody AccountLink request) {
        league.link(actor(user), ref, request.accountId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/league/scorekeepers")
    public ResponseEntity<List<ScorekeeperAccount>> scorekeepers(Authentication user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.scorekeepers(actor(user)));
    }

    @GetMapping("/api/league/scorekeepers/search")
    public ResponseEntity<List<ScorekeeperAccount>> scorekeeperCandidates(Authentication user, @RequestParam String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(league.scorekeeperCandidates(actor(user), query));
    }

    @PostMapping("/api/league/scorekeepers/{accountId}")
    public ResponseEntity<Void> setScorekeeper(Authentication user, @PathVariable long accountId,
                                               @RequestBody ScorekeeperAccess access) {
        if (access.enabled() == null) {
            throw new Rejected("account");
        }
        league.setScorekeeper(actor(user), accountId, access.enabled());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(Rejected.class)
    public ResponseEntity<Map<String, String>> reject(Rejected exception) {
        return rejection(exception);
    }

    static ResponseEntity<Map<String, String>> rejection(Rejected exception) {
        String code = exception.getMessage();
        int status = switch (code) {
            case "telegramSession" -> 401;
            case "forbidden" -> 403;
            case "missing" -> 404;
            case "unavailable", "version", "rosterVersion" -> 409;
            default -> 400;
        };
        return ResponseEntity.status(status).body(Map.of("code", code));
    }

    static Actor actor(Authentication user) {
        boolean admin = user.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_SUPER_ADMIN"));
        var principal = user.getPrincipal();
        Long ownerId = principal instanceof Owner owner ? owner.getId() : null;
        return new Actor(SecurityUtils.playerPrincipal(principal).map(PlayerPrincipal::getId).orElse(null),
                user.getName(), admin, ownerId);
    }

    public record AccountLink(long accountId) {}
    public record RosterDelegation(Long accountId) {}
    public record ScorekeeperAccess(Boolean enabled) {}
}
