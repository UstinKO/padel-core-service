package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.history.ConductHistoryCommands;
import com.padle.core.application.conduct.history.ConductSnapshots;
import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.conduct.playoff.PlayoffPairs;
import com.padle.core.application.conduct.points.AdditionalPointCommands;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.results.FinishedResults.Change;
import com.padle.core.application.conduct.results.FinishedTournamentResults;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.PublicLiveNotifications;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.padelcoreservice.service.conduct.FinishedResultsService;
import com.padle.core.padelcoreservice.util.AfterCommit;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Configuration(proxyBeanMethods = false)
@Import(FinishedTournamentResults.class)
class ConductHistoryConfiguration {
    @Bean
    FinishedResultsService.Effects finishedResultEffects(KingOfCourtService king, WebSocketService socket) {
        return new FinishedResultsService.Effects() {
            public void correctKing(Change change, Owner owner) {
                king.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
            }
            public void refreshPlayoff(long tournamentId) {
                AfterCommit.run(() -> socket.notifyTeamPlayoffStateUpdated(tournamentId));
            }
        };
    }

    @Bean
    AdditionalPointCommands additionalPointCommands(AdditionalPoints points, ConductVersions versions,
            ApplicationEventPublisher events) {
        return new AdditionalPointCommands(points, versions,
                id -> events.publishEvent(new AdditionalPointCommands.KingPointsChanged(id)));
    }

    @Bean
    ConductHistoryCommands conductHistoryCommands(ConductVersions versions, ConductSnapshots snapshots,
            PublicLiveNotifications updates, WebSocketService socket, JsonMapper json) {
        var codec = new ConductHistoryCommands.SwapSnapshot() {
            public String withSwap(String snapshot, PlayoffPairs.Outcome swap) {
                ObjectNode content = (ObjectNode) json.readTree(snapshot);
                content.set("playoffSwap", json.valueToTree(swap));
                return json.writeValueAsString(content);
            }
            public PlayoffPairs.Outcome swap(String snapshot) {
                var value = json.readTree(snapshot).get("playoffSwap");
                return value == null ? null : json.treeToValue(value, PlayoffPairs.Outcome.class);
            }
        };
        var changes = new ConductHistoryCommands.Changes() {
            public void changed(long id) { updates.changed(id); }
            public void restoredPlayoff(long id) { socket.notifyTeamPlayoffStateUpdated(id); }
        };
        return new ConductHistoryCommands(versions, snapshots, codec, changes);
    }
}
