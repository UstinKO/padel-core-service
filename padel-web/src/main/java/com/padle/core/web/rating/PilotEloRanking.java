package com.padle.core.web.rating;

import com.padle.core.application.elo.AdminPlayerRanking;
import com.padle.core.application.elo.EloPilotResults;
import com.padle.core.application.elo.EloPilotSnapshot;
import com.padle.core.application.elo.EloStandings;
import com.padle.core.web.player.IndividualRegistrationController;
import com.padle.core.web.player.PlayerDashboardViewController;
import com.padle.core.web.player.PlayerProfileViewController;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import tools.jackson.databind.ObjectMapper;

@ControllerAdvice(assignableTypes = {RankingController.class, IndividualRegistrationController.class, PlayerDashboardViewController.class, EloPlayerPage.class, PlayerProfileViewController.class})
@Profile("!preview")
@ConditionalOnProperty(name = "app.rating.pilot.enabled", havingValue = "true")
public class PilotEloRanking implements EloPilotAudience, AdminPlayerRanking {
    @Value("${app.rating.pilot.all-players:false}")
    private boolean allPlayers;
    private final EloPilotAccess access;
    private final EloPilotSnapshot snapshot;
    private final Supplier<EloStandings.Snapshot> currentSnapshot;
    private final boolean formatWeighted;
    private final Optional<EloPilotResults> refresh;

    public PilotEloRanking(ObjectMapper mapper, EloPilotSettings properties, EloPilotAccess access,
                           Optional<EloPilotResults> refresh) throws IOException {
        this(mapper, properties, access, refresh, false);
    }

    @Autowired
    public PilotEloRanking(ObjectMapper mapper, EloPilotSettings properties, EloPilotAccess access,
                           Optional<EloPilotResults> refresh,
                           @Value("${app.rating.pilot.format-weighted:false}") boolean formatWeighted) throws IOException {
        this.access = access;
        this.refresh = refresh;
        var path = Objects.requireNonNull(properties.snapshot(), "Для пилота нужен проверенный срез рейтинга");
        try (var input = Files.newInputStream(path)) {
            snapshot = mapper.readValue(input, EloPilotSnapshot.class);
        }
        this.formatWeighted = snapshot.formatWeighted() || (formatWeighted && refresh.isPresent());
        currentSnapshot = refresh.<Supplier<EloStandings.Snapshot>>map(service -> service::calculate)
                .orElse(snapshot::snapshot);
    }

    @PostConstruct
    void verifyPublicFormula() {
        if (allPlayers && !formatWeighted) {
            throw new IllegalStateException("Для общего доступа необходима новая формула рейтинга");
        }
    }

    @Override
    public boolean allows(Authentication authentication) {
        return access.allows(authentication, snapshot.aliases());
    }

    public Optional<EloStandings.Row> playerRow(long playerId) {
        long canonicalId = snapshot.aliases().getOrDefault(playerId, playerId);
        return currentSnapshot.get().rows().stream().filter(row -> row.id() == canonicalId).findFirst();
    }

    @ModelAttribute
    public void ranking(Model model, Authentication authentication, HttpServletResponse response, HttpServletRequest request) {
        access.protectResponse(response);
        if (allows(authentication) || (allPlayers && "/ranking".equals(request.getRequestURI()))) {
            EloRankingView.populate(model, currentSnapshot.get(),
                    snapshot.startStep(), snapshot.aliases());
            model.addAttribute("eloFormatWeighted", formatWeighted);
            model.addAttribute("eloFeedbackAllowed", allows(authentication));
            if ("/players/dashboard".equals(request.getRequestURI()) && allows(authentication)) {
                refresh.ifPresent(service -> model.addAttribute("unratedMixedByPlayer", service.mixedPairHistory()));
            }
        }
    }
}
