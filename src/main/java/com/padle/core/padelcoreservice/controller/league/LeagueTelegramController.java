package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Actor;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Cancellation;
import com.padle.core.padelcoreservice.controller.league.LeagueService.HistoryGame;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Response;
import com.padle.core.padelcoreservice.controller.league.LeagueService.View;
import com.padle.core.padelcoreservice.league.LeagueTelegramIdentity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Controller
@ConditionalOnProperty(name = "app.league.telegram.enabled", havingValue = "true")
public class LeagueTelegramController {
    private final LeagueService league;
    private final LeagueTelegramIdentity identity;
    private final PlayerTelegramConnections connections;
    private final PlayerProfiles profiles;

    public LeagueTelegramController(LeagueService league, LeagueTelegramIdentity identity,
                                    PlayerTelegramConnections connections, PlayerProfiles profiles) {
        this.league = league;
        this.identity = identity;
        this.connections = connections;
        this.profiles = profiles;
    }

    @GetMapping("/league/telegram")
    public String page(Model model) {
        model.addAttribute("leagueTelegram", true);
        return "league";
    }

    @PostMapping("/api/league/telegram/session")
    public ResponseEntity<Session> start(@RequestBody Launch launch) {
        String token = identity.start(launch.initData(), Instant.now())
                .orElseThrow(() -> new Rejected("telegramSession"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Session(token));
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
        Long id = connections.byUser(userId)
                .flatMap(connection -> profiles.findById(connection.playerId()))
                .filter(player -> player.activo() && player.emailConfirmado() && !player.isGuestAccount())
                .map(PlayerProfiles.Profile::id).orElse(null);
        return new Actor(id, id == null ? "telegram" : "telegram:" + id, false);
    }

    public record Session(String token) {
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
