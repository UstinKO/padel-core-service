package com.padle.core.application.vouchers;

import com.padle.core.application.conduct.history.ConductSnapshots;
import com.padle.core.application.tournament.TournamentAccessLookup;
import com.padle.core.application.vouchers.VoucherStore.Renderer;
import com.padle.core.application.vouchers.VoucherStore.Templates;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static com.padle.core.application.vouchers.VoucherAwards.Failure.*;

public class VoucherService {
    private static final String TEMPLATE = "SIXTY-HWS-v2";
    private final VoucherPodium results;
    private final VoucherStore store;
    private final Renderer renderer;
    private final ConductSnapshots snapshots;
    private final TournamentAccessLookup tournaments;
    private final Templates templates;
    private final Clock clock;

    public VoucherService(VoucherPodium results, VoucherStore store, Renderer renderer, ConductSnapshots snapshots,
                          TournamentAccessLookup tournaments, Templates templates, Clock clock) {
        this.results = results;
        this.store = store;
        this.renderer = renderer;
        this.snapshots = snapshots;
        this.tournaments = tournaments;
        this.templates = templates;
        this.clock = clock;
    }

    public record Context(Podium podium, LocalDate today, LocalDate expires, boolean enabled) {}
    public record Review(Preview preview, String version, List<byte[]> images, List<String> instructions) {}
    public record Register(List<Entry> entries, List<Audit> history) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Context context(long tournament) {
        var podium = results.read(tournament);
        var today = today(podium);
        return new Context(podium, today, today.plusMonths(3), allowed(tournament));
    }

    private boolean allowed(long tournament) {
        return tournaments.findTournament(tournament)
                .map(t -> t.ownerId() != null && templates.enabled(t.ownerId())).orElse(false);
    }

    public LocalDate today(Podium podium) {
        return LocalDate.now(clock.withZone(ZoneId.of(podium.zone())));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Review review(long tournament, Draft draft) {
        return render(prepare(tournament, draft), null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Review reviewReplacement(long tournament, UUID original, Draft draft) {
        return render(replacement(prepare(tournament, draft), original, store.list(tournament)), original);
    }

    private Review render(Preview preview, UUID original) {
        var images = preview.lines().stream().map(line -> renderer.render(
                new Document(null, null, preview, line, renderer.terms(line.language()), TEMPLATE))).toList();
        return new Review(preview, version(preview, original), images, instructions(preview));
    }

    private List<String> instructions(Preview preview) {
        boolean standard = preview.expires().equals(preview.issued().plusMonths(3));
        return preview.lines().stream().map(line -> renderer.instructions(line.language(), standard)).toList();
    }

    private Preview prepare(long tournament, Draft draft) {
        require(allowed(tournament), TEMPLATE_DENIED);
        var podium = results.read(tournament);
        return calculate(podium, draft, today(podium));
    }

    // Награда принадлежит месту и позиции в паре. Получателя заново определяет проведение.
    private Preview replacement(Preview preview, UUID original, List<Entry> previous) {
        var old = previous.stream().filter(e -> e.document().code().equals(original)).findFirst()
                .orElseThrow(() -> new Rejected(NOT_FOUND));
        require(old.revoked() && !old.used() && previous.stream().noneMatch(e -> original.equals(e.document().replaces())), STALE);
        var snapshot = old.document().snapshot();
        require(!preview.expires().isBefore(snapshot.expires()), INVALID);
        int index = snapshot.podium().winners().indexOf(old.document().line().winner());
        require(index >= 0 && preview.podium().winners().size() == snapshot.podium().winners().size(), AMBIGUOUS);
        var winner = preview.podium().winners().get(index);
        var line = preview.lines().stream().filter(l -> l.winner().equals(winner)).findFirst()
                .orElseThrow(() -> new Rejected(INVALID));
        for (var entry : previous) {
            if (entry.revoked()) continue;
            var other = entry.document().line().winner();
            require(!other.slot().equals(winner.slot()) && (winner.playerId() == null ||
                    !winner.playerId().equals(other.playerId())), ISSUED);
            require(entry.document().snapshot().podium().winners().indexOf(other) != index, ISSUED);
        }
        return new Preview(preview.podium(), preview.prizes(), preview.issued(), preview.expires(), List.of(line), line.amount());
    }

    private String version(Preview preview, UUID original) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            var rules = preview.lines().stream().map(line -> renderer.terms(line.language())).toList();
            return HexFormat.of().formatHex(hash.digest((TEMPLATE + preview + rules + instructions(preview) + (original == null ? "" : original)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    @Transactional
    public Register issue(long tournament, long actor, Confirmation confirmation) {
        return issue(tournament, actor, confirmation, null);
    }

    @Transactional
    public Register replace(long tournament, long actor, UUID original, Confirmation confirmation) {
        require(original != null && confirmation != null && confirmation.replace(), INVALID);
        return issue(tournament, actor, confirmation, original);
    }

    private Register issue(long tournament, long actor, Confirmation confirmation, UUID original) {
        require(confirmation != null && confirmation.request() != null, INVALID);
        snapshots.lockTournament(tournament).orElseThrow(() -> new Rejected(NOT_FOUND));
        var previous = store.list(tournament);
        var retry = previous.stream().filter(e -> e.document().request().equals(confirmation.request())).findFirst();
        if (retry.isPresent()) {
            var saved = retry.orElseThrow().document();
            require(Objects.equals(saved.replaces(), original) && saved.snapshot().prizes().equals(confirmation.draft())
                    && version(saved.snapshot(), original).equals(confirmation.version()), STALE);
            return register(tournament);
        }
        if (original == null) {
            require(previous.stream().allMatch(Entry::revoked), ISSUED);
            require(previous.isEmpty() || confirmation.replace(), ISSUED);
        }
        var preview = prepare(tournament, confirmation.draft());
        if (original != null) preview = replacement(preview, original, previous);
        else for (var prior : previous) require(!preview.expires().isBefore(prior.document().snapshot().expires()), INVALID);
        require(!preview.lines().isEmpty(), INVALID);
        require(version(preview, original).equals(confirmation.version()), STALE);
        var instructions = instructions(preview);
        for (int index = 0; index < preview.lines().size(); index++) {
            var line = preview.lines().get(index);
            var doc = new Document(UUID.randomUUID(), confirmation.request(), preview, line,
                    renderer.terms(line.language()), TEMPLATE, original, instructions.get(index));
            store.insert(doc, renderer.render(doc), reminder(preview.issued(), preview.expires()));
            store.record(doc.code(), actor, new Change(Action.ISSUE, 0, preview.issued(), ""));
        }
        return register(tournament);
    }

    public Entry deliverable(long tournament, UUID code) {
        snapshots.lockTournament(tournament).orElseThrow(() -> new Rejected(NOT_FOUND));
        var entry = store.list(tournament).stream().filter(e -> e.document().code().equals(code))
                .findFirst().orElseThrow(() -> new Rejected(NOT_FOUND));
        var snapshot = entry.document().snapshot();
        require(!entry.revoked() && !entry.used() && !today(snapshot.podium()).isAfter(snapshot.expires()), STALE);
        require(allowed(tournament), TEMPLATE_DENIED);
        var podium = results.read(tournament);
        var recipient = entry.document().line().winner();
        require(podium.winners().stream().anyMatch(w -> w.place() == recipient.place()
                && w.slot().equals(recipient.slot()) && Objects.equals(w.playerId(), recipient.playerId())
                && w.name().equals(recipient.name())), STALE);
        return entry;
    }

    @Transactional(readOnly = true)
    public Register register(long tournament) {
        return new Register(store.list(tournament), store.history(tournament));
    }

    @Transactional
    public Register change(long tournament, long actor, UUID code, Change change) {
        snapshots.lockTournament(tournament).orElseThrow(() -> new Rejected(NOT_FOUND));
        var entry = store.list(tournament).stream().filter(e -> e.document().code().equals(code))
                .findFirst().orElseThrow(() -> new Rejected(NOT_FOUND));
        require(change != null && change.action() != null && !entry.revoked() && entry.revision() == change.revision(), STALE);
        require(change.reason() != null && !change.reason().isBlank() && change.reason().length() <= 400, INVALID);
        var snapshot = entry.document().snapshot();
        var now = today(snapshot.podium());
        switch (change.action()) {
            case ISSUE -> throw new Rejected(INVALID);
            case USED -> require(!entry.used() && change.date() != null && !change.date().isBefore(snapshot.issued())
                    && !change.date().isAfter(now) && !change.date().isAfter(snapshot.expires()), INVALID);
            case CORRECT -> require(entry.used(), INVALID);
            case VOID -> require(!entry.used(), INVALID);
        }
        store.record(code, actor, new Change(change.action(), change.revision(),
                change.action() == Action.USED ? change.date() : now, change.reason().strip()));
        return register(tournament);
    }

    @Transactional(readOnly = true)
    public byte[] png(long tournament, UUID code) {
        return store.png(tournament, code).orElseThrow(() -> new Rejected(NOT_FOUND));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] zip(long tournament) {
        var active = store.list(tournament).stream().filter(e -> !e.revoked()).toList();
        require(!active.isEmpty(), NOT_FOUND);
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var entry : active) {
                var code = entry.document().code();
                zip.putNextEntry(new ZipEntry(code + ".png"));
                zip.write(png(tournament, code));
                zip.closeEntry();
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        return bytes.toByteArray();
    }
}
