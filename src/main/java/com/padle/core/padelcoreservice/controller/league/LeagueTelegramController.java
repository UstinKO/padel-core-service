package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.padelcoreservice.controller.league.LeagueService.Actor;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Cancellation;
import com.padle.core.padelcoreservice.controller.league.LeagueService.HistoryGame;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Response;
import com.padle.core.padelcoreservice.controller.league.LeagueService.View;
import com.padle.core.padelcoreservice.league.LeagueTelegramIdentity;
import com.padle.core.padelcoreservice.league.LeagueTelegramMembership;
import com.padle.core.padelcoreservice.league.LeagueTelegramMembership.Status;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Controller
@ConditionalOnProperty(name = "app.league.telegram.enabled", havingValue = "true")
public class LeagueTelegramController {
    private final LeagueService league;
    private final LeagueTelegramIdentity identity;
    private final LeagueTelegramMembership membership;

    public LeagueTelegramController(LeagueService league, LeagueTelegramIdentity identity,
                                    LeagueTelegramMembership membership) {
        this.league = league;
        this.identity = identity;
        this.membership = membership;
    }

    @GetMapping("/league/telegram")
    public String page(Model model) {
        model.addAttribute("leagueTelegram", true);
        return "league";
    }

    @PostMapping("/api/league/telegram/session")
    public ResponseEntity<Session> start(@RequestBody Launch launch) {
        var session = identity.start(launch.initData(), Instant.now())
                .orElseThrow(() -> new Rejected("telegramSession"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Session(session.token(), membership.connect(session.user())));
    }

    @GetMapping("/api/league/telegram")
    public ResponseEntity<View> view(HttpServletRequest request, @RequestParam(defaultValue = "0") int offset,
                                     @RequestParam(required = false) Instant from,
                                     @RequestParam(required = false) Instant until) {
        return LeagueController.view(league, actor(request), offset, from, until);
    }

    @PostMapping("/api/league/telegram/days")
    public ResponseEntity<List<HistoryGame>> publish(HttpServletRequest request, @RequestBody Publication publication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(league.publish(actor(request), publication));
    }

    @PostMapping(path = "/api/league/telegram/days/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<HistoryGame>> publishWithPhoto(HttpServletRequest request,
            @RequestPart Publication publication, @RequestPart MultipartFile photo,
            @RequestPart(required = false) String caption) {
        var author = actor(request);
        if (author.id() == null && !author.admin()) throw new Rejected("forbidden");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(league.publish(author, publication, LeaguePublicationPhoto.read(photo, caption)));
    }

    @PostMapping("/api/league/telegram/games/{id}/review")
    public ResponseEntity<Void> review(HttpServletRequest request, @PathVariable String id, @RequestBody Response response) {
        league.review(actor(request), id, response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/league/telegram/games/{id}/void")
    public ResponseEntity<Void> voidResult(HttpServletRequest request, @PathVariable String id, @RequestBody Cancellation cancellation) {
        league.voidResult(actor(request), id, cancellation);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(Rejected.class)
    public ResponseEntity<Map<String, String>> reject(Rejected exception) {
        return LeagueController.rejection(exception);
    }

    private Actor actor(HttpServletRequest request) {
        // Telegram-сессия не выдаёт прав администратора и не авторизует другие разделы сайта.
        long userId = identity.user(request.getHeader(LeagueTelegramIdentity.HEADER))
                .orElseThrow(() -> new Rejected("telegramSession"));
        Long id = membership.playerId(userId).orElse(null);
        return new Actor(id, id == null ? "telegram" : "telegram:" + id, false);
    }

    public record Session(String token, Status membership) {
        @Override
        public String toString() {
            return "Session[token=redacted]";
        }
    }

    public record Launch(String initData) {
        @Override
        public String toString() {
            return "Launch[initData=redacted]";
        }
    }
}
