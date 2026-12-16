package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.application.telegram.TelegramCampaignStore.Header;
import com.padle.core.application.telegram.TelegramCampaignStore.Link;
import com.padle.core.application.telegram.TelegramCampaignStore.NewCampaign;
import com.padle.core.application.telegram.TelegramCampaignStore.NewRecipient;
import com.padle.core.application.telegram.TelegramCampaignStore.StoredRecipient;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TelegramMessagePreviewService;
import com.padle.core.web.telegram.CampaignModels.*;
import com.padle.core.web.telegram.TelegramAudienceModels.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Stream;
import java.util.stream.Collectors;
import io.micrometer.core.annotation.Timed;
import com.padle.core.padelcoreservice.mapper.TelegramAudienceMapper;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TelegramCampaignService {
    private final TelegramCampaignStore store;
    private final TelegramMessagePreviewService preview;
    private final CampaignAudienceGuard guard;
    private final PlayerTelegramStore connections;
    private final TelegramAudienceData audience;
    private final TelegramAudienceMapper mapper;

    @Transactional
    public Prepared prepare(Owner session, Prepare request) {
        var actor = guard.actor(session.getId());
        guard.scope(actor, request.selection().tournamentId());
        String hash = fingerprint(request);
        var prior = store.byRequest(actor.getId(), request.requestId());
        if (prior.isPresent()) {
            return prepared(checkFingerprint(prior.orElseThrow(), hash), actor);
        }
        connections.guardConnections();
        var result = preview.preview(actor, request.selection());
        var texts = request.versions();
        if (request.texts() != null && !texts.localized() && !result.recipients().isEmpty()) {
            throw new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, "TELEGRAM_TRANSLATION_REQUIRED");
        }
        String text = request.selection().text();
        result.recipients().forEach(candidate -> message(texts, text, candidate.language(), true));
        var creation = store.create(new NewCampaign(actor.getId(), actor.getFirstName() + " " + actor.getLastName(),
                request.selection().tournamentId(), request.requestId(), hash, text, "MESSAGE", null, CampaignTextSnapshots.toStored(texts)));
        var header = checkFingerprint(creation.header(), hash);
        if (creation.created()) {
            var storedTexts = CampaignTextSnapshots.fromStored(header.texts());
            Stream.concat(result.recipients().stream(), result.unavailable().stream())
                    .forEach(candidate -> {
                        var connection = store.connection(candidate.playerId());
                        String recipientText = message(storedTexts, header.text(), candidate.language(), false);
                        var recipient = connection
                                .map(link -> snapshot(candidate, link, recipientText, storedTexts.localized()))
                                .orElseGet(() -> snapshot(candidate, null, recipientText, storedTexts.localized()));
                        store.add(header.id(), recipient);
                    });
        }
        return prepared(header, actor);
    }

    private NewRecipient snapshot(Candidate candidate, @Nullable Link link, String text, boolean localized) {
        boolean available = candidate.availability() == Availability.AVAILABLE;
        String state = available && link != null ? "PENDING" : "SKIPPED";
        String reason = available && link == null ? "CONNECTION_CHANGED" : candidate.availability().name();
        String groups = candidate.groups().stream().map(Enum::name).sorted().collect(Collectors.joining(","));
        return new NewRecipient(candidate.playerId(), candidate.name(), candidate.category().name(), groups,
                link, state, reason, localized ? candidate.language() : null, text);
    }

    private String message(Texts texts, String legacy, String language, boolean required) {
        if (!texts.localized()) {
            return legacy;
        }
        String text = texts.forLanguage(language);
        if (required && text.isBlank()) {
            throw new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, "TELEGRAM_TRANSLATION_REQUIRED", language);
        }
        return text;
    }

    private Header checkFingerprint(Header header, String fingerprint) {
        if (!header.fingerprint().equals(fingerprint)) throw new AccountException(HttpStatus.CONFLICT,"TELEGRAM_CAMPAIGN_CHANGED");
        return header;
    }
    private String fingerprint(Prepare request) {
        var selection = request.selection();
        var texts = request.versions();
        String audience = Objects.toString(selection.tournamentId(), "global") + ":" + sorted(selection.groups())
                + ":" + sorted(selection.categories()) + ":" + sorted(selection.includedPlayerIds())
                + ":" + sorted(selection.excludedPlayerIds());
        String source = selection.text();
        if (request.texts() == null) {
            return PlayerTelegramLinks.hash(audience + ":" + source);
        }
        return PlayerTelegramLinks.hash("localized:v1:" + audience + ":" + source.length() + ":" + source
                + ":" + texts.es().length() + ":" + texts.es() + ":" + texts.ru().length() + ":" + texts.ru()
                + ":" + texts.en().length() + ":" + texts.en());
    }
    private String sorted(Set<?> values) { return values.stream().map(Object::toString).sorted().collect(Collectors.joining(",")); }

    private Prepared prepared(Header header, Owner actor) {
        var rows = store.rows(header.id());
        var available = rows.stream().filter(row -> row.state().equals("PENDING")).map(this::candidate).toList();
        var unavailable = rows.stream().filter(row -> !row.state().equals("PENDING")).map(this::candidate).toList();
        boolean ready = header.state().equals("DRAFT") && header.expiresAt().isAfter(OffsetDateTime.now())
                && guard.ready(header.tournamentId());
        var texts = CampaignTextSnapshots.fromStored(header.texts());
        boolean canTest = ready && guard.self(actor, header.tournamentId())
                .flatMap(link -> audience.player(link.playerId()))
                .filter(player -> !texts.localized() || !texts.forLanguage(player.locale().getLanguage()).isBlank())
                .isPresent();
        return new Prepared(header.id(), header.text(), available, unavailable, rows.size(), ready,
                canTest, header.expiresAt(), texts);
    }
    private Candidate candidate(StoredRecipient row) {
        Set<Group> groups = row.groups().isBlank() ? Set.of() : Arrays.stream(row.groups().split(","))
                .map(Group::valueOf).collect(Collectors.toSet());
        Availability availability = row.state().equals("PENDING") ? Availability.AVAILABLE
                : Arrays.stream(Availability.values()).filter(value -> value.name().equals(row.reason())).findFirst().orElse(Availability.NOT_CONNECTED);
        return new Candidate(row.playerId(),row.name(),Nivel.valueOf(row.category()),groups,availability,row.language());
    }
    @Transactional
    public View confirm(Owner session, UUID id) {
        var actor = guard.actor(session.getId());
        var header = owned(actor,id);
        guard.requireEnabled(header.tournamentId());
        if (!header.state().equals("DRAFT")) return view(actor,header);
        if (header.expiresAt().isBefore(OffsetDateTime.now())) throw new AccountException(HttpStatus.CONFLICT,"TELEGRAM_CAMPAIGN_EXPIRED");
        connections.guardConnections();
        recheck(header);
        store.queue(id);
        return view(actor,required(id));
    }
    private void recheck(Header header) {
        store.rows(header.id()).stream().filter(row -> row.state().equals("PENDING") || row.state().equals("FAILED"))
                .forEach(row -> guard.reason(header,row).ifPresent(reason -> store.result(header.id(),row.playerId(),"SKIPPED",reason)));
    }
    @Transactional
    public View test(Owner session, UUID sourceId, Action action) {
        var actor = guard.actor(session.getId());
        var source = owned(actor, sourceId);
        if (!source.state().equals("DRAFT") || source.expiresAt().isBefore(OffsetDateTime.now())) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_CAMPAIGN_EXPIRED");
        }
        guard.requireEnabled(source.tournamentId());
        connections.guardConnections();
        var self = guard.self(actor, source.tournamentId())
                .orElseThrow(() -> new AccountException(HttpStatus.CONFLICT, "TELEGRAM_TEST_UNAVAILABLE"));
        String hash = PlayerTelegramLinks.hash("test:" + sourceId);
        var creation = store.create(new NewCampaign(actor.getId(), source.author(), source.tournamentId(),
                action.requestId(), hash, source.text(), "TEST", sourceId, source.texts()));
        var header = checkFingerprint(creation.header(), hash);
        if (creation.created()) {
            var player = audience.player(self.playerId()).orElseThrow();
            var texts = CampaignTextSnapshots.fromStored(source.texts());
            String text = message(texts, source.text(), player.locale().getLanguage(), true);
            store.add(header.id(), snapshot(mapper.candidate(player, Set.of(), Availability.AVAILABLE),
                    self, text, texts.localized()));
            store.queue(header.id());
        }
        return view(actor, required(header.id()));
    }
    @Transactional
    public View retry(Owner session, UUID id, Action action) {
        var actor = guard.actor(session.getId());
        var header = owned(actor,id);
        guard.requireEnabled(header.tournamentId());
        if (!store.action(id,action.requestId())) return view(actor,header);
        if (!header.state().equals("FINISHED")) throw new AccountException(HttpStatus.CONFLICT,"TELEGRAM_CAMPAIGN_CHANGED");
        connections.guardConnections(); recheck(header); store.retry(id); store.finishCampaigns();
        return view(actor,required(id));
    }
    public View get(Owner session, UUID id) {
        var actor = guard.actor(session.getId()); var header = required(id);
        if (!actor.isSuperAdmin()) guard.scope(actor,header.tournamentId());
        return view(actor,header);
    }
    @Timed("telegram.campaign.history")
    public List<View> history(Owner session, Long event, int page) {
        var actor = guard.actor(session.getId()); guard.scope(actor,event);
        return store.history(event,page).stream().map(header -> view(actor,header)).toList();
    }
    private Header owned(Owner actor, UUID id) {
        var header = store.lock(id).orElseThrow(this::notFound);
        if (header.ownerId() != actor.getId()) {
            throw new AccessDeniedException("Нельзя подтвердить чужой черновик");
        }
        guard.scope(actor, header.tournamentId());
        return header;
    }
    private Header required(UUID id) {
        return store.find(id).orElseThrow(this::notFound);
    }

    private AccountException notFound() {
        return new AccountException(HttpStatus.NOT_FOUND, "TELEGRAM_CAMPAIGN_NOT_FOUND");
    }

    private View view(Owner actor, Header header) {
        boolean own = actor.getId() == header.ownerId();
        var texts = CampaignTextSnapshots.fromStored(header.texts());
        var rows = store.rows(header.id());
        var recipients = rows.stream().map(row -> new Recipient(row.playerId(), row.name(), row.state(), row.reason(), row.attempt(),
                row.language(), row.text().isEmpty() && !texts.localized() ? header.text() : row.text())).toList();
        return new View(header.id(), header.tournamentId(), header.author(), header.text(), header.kind(), header.state(),
                header.createdAt(), recipients,
                own && guard.ready(header.tournamentId()) && header.state().equals("DRAFT") && header.expiresAt().isAfter(OffsetDateTime.now())
                        && rows.stream().anyMatch(row -> row.state().equals("PENDING")),
                own && guard.ready(header.tournamentId()) && header.state().equals("FINISHED")
                        && rows.stream().anyMatch(row -> row.state().equals("FAILED")), texts);
    }
}
