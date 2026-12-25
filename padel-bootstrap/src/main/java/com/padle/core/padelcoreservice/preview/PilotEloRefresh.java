package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.application.elo.EloPilotResults;
import com.padle.core.application.elo.EloPilotSnapshot;
import com.padle.core.application.elo.EloRefreshSource;
import com.padle.core.application.elo.PreviewEloReplay.Event;
import com.padle.core.padelcoreservice.rating.EloPilotProperties;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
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
        super(new JsonArchiveEvents(mapper), mapper.readValue(history, EloRefreshSource.class), mapper.readValue(snapshot, EloPilotSnapshot.class),
                history, snapshot, new PreviewEloLiveEvents(storage, king, americano, playoff).results(), storage,
                formatWeighted, excludeMixedPairs);
    }

    private record JsonArchiveEvents(ObjectMapper mapper) implements ArchiveEvents {
        @Override
        public Event readUpload(byte[] data) {
            try {
                var event = mapper.readTree(data).required("event");
                if (!event.isObject()) {
                    throw new IllegalArgumentException("Некорректный архивный турнир");
                }
                return mapper.treeToValue(event, Event.class);
            } catch (JacksonException invalid) {
                throw new IllegalArgumentException("Некорректный архивный турнир", invalid);
            }
        }

        @Override
        public Event readStored(String json) {
            return mapper.readValue(json, Event.class);
        }

        @Override
        public String writeEvent(Event event) {
            return mapper.writeValueAsString(event);
        }

        @Override
        public byte[] writeArchive(List<String> events) {
            return mapper.writeValueAsBytes(events.stream().map(mapper::readTree).toList());
        }
    }
}
