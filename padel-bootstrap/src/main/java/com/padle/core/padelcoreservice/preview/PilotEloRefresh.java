package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.application.elo.EloPilotResults;
import com.padle.core.application.elo.EloPilotSnapshot;
import com.padle.core.application.elo.EloRefreshSource;
import com.padle.core.padelcoreservice.rating.EloPilotProperties;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** Чтение результатов без тестовых фикстур, записей рейтинга и таблиц исправлений preview. */
@Service
@Profile("!preview")
@ConditionalOnProperty(name = {"app.rating.pilot.enabled", "app.rating.pilot.auto-refresh"}, havingValue = "true")
public class PilotEloRefresh extends EloPilotResults {
    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties, Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff)
            throws IOException {
        this(mapper, properties, historyPath, storage, king, americano, playoff, false, false);
    }

    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties, Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff,
                           boolean formatWeighted) throws IOException {
        this(mapper, properties, historyPath, storage, king, americano, playoff, formatWeighted, false);
    }

    @Autowired
    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties,
                           @Value("${app.rating.pilot.history}") Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff,
                           @Value("${app.rating.pilot.format-weighted:false}") boolean formatWeighted,
                           @Value("${app.rating.pilot.exclude-mixed-pairs:true}") boolean excludeMixedPairs)
            throws IOException {
        this(mapper, Files.readAllBytes(historyPath), Files.readAllBytes(properties.snapshot()),
                storage, king, americano, playoff, formatWeighted, excludeMixedPairs);
    }

    private PilotEloRefresh(ObjectMapper mapper, byte[] history, byte[] snapshot, EloMatchHistory storage,
            KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff, boolean formatWeighted,
            boolean excludeMixedPairs) {
        super(mapper.readValue(history, EloRefreshSource.class), mapper.readValue(snapshot, EloPilotSnapshot.class),
                history, snapshot, new PreviewEloLiveEvents(storage, king, americano, playoff).results(), storage,
                formatWeighted, excludeMixedPairs);
    }
}
