package com.padle.core.web.rating;

import com.padle.core.application.elo.EloStandings;
import com.padle.core.application.elo.PreviewEloResults;
import com.padle.core.web.player.IndividualRegistrationController;
import com.padle.core.web.player.PlayerDashboardViewController;
import com.padle.core.web.player.PlayerProfileViewController;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import tools.jackson.databind.ObjectMapper;

@ControllerAdvice(assignableTypes = {RankingController.class, IndividualRegistrationController.class, PlayerDashboardViewController.class, EloPlayerPage.class, PlayerProfileViewController.class})
@Profile("preview")
@ConditionalOnProperty("app.preview.elo-snapshot")
public class PreviewEloRanking implements EloPilotAudience, EloStandings {
    private final Snapshot snapshot;
    private final Optional<PreviewEloResults> history;
    private final EloPilotAccess pilot;

    public PreviewEloRanking(ObjectMapper mapper, @Value("${app.preview.elo-snapshot}") Path path,
                             Optional<PreviewEloResults> history, EloPilotAccess pilot) throws IOException {
        this.history = history;
        this.pilot = pilot;
        try (var input = Files.newInputStream(path)) {
            var imported = mapper.readValue(input, Snapshot.class);
            snapshot = new Snapshot(imported.asOf(), List.copyOf(imported.rows()));
        }
        if (snapshot.asOf() == null || snapshot.rows().isEmpty()) {
            throw new IllegalArgumentException("Нет даты или игроков в срезе Elo");
        }
    }

    @Override
    public boolean allows(Authentication authentication) {
        return pilot.allows(authentication, history.map(PreviewEloResults::aliases).orElse(Map.of()));
    }

    @ModelAttribute
    public void ranking(Model model, Authentication authentication, HttpServletResponse response) {
        var aliases = history.map(PreviewEloResults::aliases).orElse(Map.of());
        pilot.protectResponse(response);
        if (!allows(authentication)) {
            return;
        }
        var current = history.map(source -> source.calculate(snapshot.asOf())).orElse(snapshot);
        int startStep = history.map(PreviewEloResults::startStep).orElse(0);
        EloRankingView.populate(model, current, startStep, aliases);
    }
}
