package com.padle.core.application.vouchers;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static com.padle.core.application.vouchers.VoucherAwards.Failure.*;
import static com.padle.core.application.vouchers.VoucherLog.*;
import static com.padle.core.application.vouchers.VoucherReminder.*;

public class VoucherDispatch {
    public record Command(UUID request, int revision, int attempts, String text, boolean confirmed) {}
    public record Options(UUID code, boolean telegram, boolean whatsapp) {}
    public record Report(List<Options> options, List<Attempt> history, boolean botEnabled, boolean remindersEnabled) {}
    public record Chat(String phone) {}
    public interface Boundary { <T> T isolated(Supplier<T> work); }

    private final VoucherService vouchers;
    private final VoucherChannels channels;
    private final VoucherLog log;
    private final Boundary boundary;
    private final Clock clock;

    public VoucherDispatch(VoucherService vouchers, VoucherChannels channels, VoucherLog log, Boundary boundary, Clock clock) {
        this.vouchers = vouchers;
        this.channels = channels;
        this.log = log;
        this.boundary = boundary;
        this.clock = clock;
    }

    public Report report(long tournament) {
        var options = vouchers.register(tournament).entries().stream().filter(e -> !e.revoked() && !e.used()).map(e -> {
            var contact = channels.contact(tournament, e.document().line().winner().playerId());
            return new Options(e.document().code(), contact.chat().isPresent(), contact.phone() != null);
        }).toList();
        return new Report(options, log.list(tournament), channels.settings().telegram(), channels.settings().reminders());
    }

    public Chat whatsapp(long tournament, long actor, UUID code, Command command) {
        validate(command);
        return boundary.isolated(() -> {
            var entry = vouchers.deliverable(tournament, code);
            var documents = attempts(tournament, code, Purpose.DOCUMENT);
            require(entry.revision() == command.revision() && documents.size() == command.attempts(), STALE);
            require(documents.stream().noneMatch(a -> a.state() == State.UNKNOWN), ISSUED);
            var contact = channels.contact(tournament, entry.document().line().winner().playerId());
            require(contact.phone() != null, INVALID);
            if (attempts(tournament, code, Purpose.WHATSAPP).stream().noneMatch(a -> a.request().equals(command.request()))) {
                log.start(code, Purpose.WHATSAPP, Channel.WHATSAPP, command.request(), actor);
                log.finish(command.request(), State.PREPARED, null, null);
            }
            return new Chat(contact.phone());
        });
    }

    public Report send(long tournament, long actor, UUID code, Command command) {
        validate(command);
        boolean claimed = boundary.isolated(() -> {
            var entry = vouchers.deliverable(tournament, code);
            var attempts = attempts(tournament, code, Purpose.DOCUMENT);
            if (attempts.stream().anyMatch(a -> a.request().equals(command.request()))) return false;
            require(command.attempts() == attempts.size() && entry.revision() == command.revision(), STALE);
            require(attempts.stream().noneMatch(a -> a.state() == State.SENT || a.state() == State.UNKNOWN), ISSUED);
            require(channels.contact(tournament, entry.document().line().winner().playerId()).chat().isPresent(), INVALID);
            log.start(code, Purpose.DOCUMENT, Channel.TELEGRAM, command.request(), actor);
            return true;
        });
        if (claimed) submit(new Due(tournament, code), command.request(), Channel.TELEGRAM, command, 0);
        return report(tournament);
    }

    private void validate(Command command) {
        require(command != null && command.confirmed() && command.request() != null && command.text() != null
                && !command.text().isBlank() && command.text().length() <= 1024, INVALID);
    }

    private List<Attempt> attempts(long tournament, UUID code, Purpose purpose) {
        return log.list(tournament).stream().filter(a -> a.code().equals(code) && a.purpose() == purpose).toList();
    }

    public void scheduled() {
        if (!channels.settings().reminders()) return;
        for (var due : log.due(OffsetDateTime.now(clock))) {
            var request = UUID.randomUUID();
            boundary.isolated(() -> claim(due, request))
                    .ifPresent(plan -> submit(due, request, plan.channel(), null, plan.previous()));
        }
    }

    private record Plan(Channel channel, int previous) {}

    private Optional<Plan> claim(Due due, UUID request) {
        Entry entry;
        try {
            entry = vouchers.deliverable(due.tournament(), due.code());
        } catch (Rejected stale) {
            var past = attempts(due.tournament(), due.code(), Purpose.REMINDER);
            if (stale.reason != NOT_FOUND && (past.isEmpty() || past.get(0).retryAt() != null)) {
                recordSkip(due, request, State.SKIPPED);
            }
            return Optional.empty();
        }
        var prior = attempts(due.tournament(), due.code(), Purpose.REMINDER);
        if (!prior.isEmpty()) {
            var latest = prior.get(0);
            if ((latest.state() != State.FAILED && latest.state() != State.FALLBACK) || latest.retryAt() == null
                    || latest.retryAt().isAfter(OffsetDateTime.now(clock))) return Optional.empty();
        }
        var contact = channels.contact(due.tournament(), entry.document().line().winner().playerId());
        boolean fallback = !prior.isEmpty() && prior.get(0).state() == State.FALLBACK;
        var decision = next(entry, vouchers.today(entry.document().snapshot().podium()), contact.chat().isPresent(),
                contact.email() != null, fallback ? Outcome.FAILED : Outcome.PENDING, Outcome.PENDING);
        if (decision == Next.UNDELIVERABLE) recordSkip(due, request, State.UNDELIVERABLE);
        if (decision != Next.TELEGRAM && decision != Next.EMAIL) return Optional.empty();
        var channel = decision == Next.TELEGRAM ? Channel.TELEGRAM : Channel.EMAIL;
        log.start(due.code(), Purpose.REMINDER, channel, request, null);
        return Optional.of(new Plan(channel, prior.size()));
    }

    private void recordSkip(Due due, UUID request, State state) {
        log.start(due.code(), Purpose.REMINDER, Channel.NONE, request, null);
        log.finish(request, state, null, null);
    }

    // UNKNOWN фиксируется до внешнего вызова. Потеря ответа или откат второй транзакции запрещает повтор.
    private void submit(Due due, UUID request, Channel channel, Command manual, int previous) {
        boundary.isolated(() -> {
            try {
                var entry = vouchers.deliverable(due.tournament(), due.code());
                var doc = entry.document();
                var recipient = channels.contact(due.tournament(), doc.line().winner().playerId());
                if (manual != null) require(entry.revision() == manual.revision(), STALE);
                if (channel == Channel.TELEGRAM && recipient.chat().isEmpty() || channel == Channel.EMAIL && recipient.email() == null) {
                    finish(request, channel, new VoucherChannels.Result(State.FAILED, null, true), manual, previous);
                    return null;
                }
                byte[] png = manual == null ? null : vouchers.png(due.tournament(), due.code());
                VoucherChannels.Result result;
                try {
                    result = channels.deliver(channel, doc, recipient, manual == null ? null : manual.text().strip(), png);
                } catch (RuntimeException uncertain) {
                    result = new VoucherChannels.Result(State.UNKNOWN, null, false);
                }
                finish(request, channel, result, manual, previous);
            } catch (Rejected stale) {
                log.finish(request, State.SKIPPED, null, null);
            }
            return null;
        });
    }

    private void finish(UUID request, Channel channel, VoucherChannels.Result result, Command manual, int previous) {
        OffsetDateTime retry = null;
        State state = result.state();
        if (manual == null && state == State.FAILED) {
            if (channel == Channel.EMAIL) state = State.UNDELIVERABLE;
            else if (result.blocked() || previous >= 1) {
                state = State.FALLBACK;
                retry = OffsetDateTime.now(clock);
            } else retry = OffsetDateTime.now(clock).plusMinutes(30);
        }
        log.finish(request, state, result.messageId(), retry);
    }
}
