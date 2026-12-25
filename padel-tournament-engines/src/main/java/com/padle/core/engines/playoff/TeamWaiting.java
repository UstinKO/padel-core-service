package com.padle.core.engines.playoff;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class TeamWaiting {
    public record Interval(long id, LocalDateTime started, LocalDateTime completed, boolean terminal, String stage, boolean finished) {
        public Interval(long id, LocalDateTime started, LocalDateTime completed, boolean terminal, String stage) {
            this(id, started, completed, terminal, stage, completed != null);
        }
        public Interval(long id, LocalDateTime started, LocalDateTime completed, boolean terminal) {
            this(id, started, completed, terminal, "QUALIFICATION", completed != null);
        }
    }
    public record Context(LocalDateTime readyAt, LocalDateTime plannedStart, LocalDateTime finishedAt,
                   boolean attended, boolean eligible) {}
    public record Pause(Long previousMatchId, Long nextMatchId, String fromStage, String toStage,
                 LocalDateTime since, LocalDateTime until, Long seconds, boolean current) {}
    public record Waiting(Long currentSeconds, long maximumSeconds, long totalSeconds, LocalDateTime since,
                   Long firstSeconds, boolean complete, String state, List<Pause> intervals) {}

    public static Waiting calculate(List<Interval> matches, LocalDateTime now) {
        return calculate(new Context(null, null, null, true, true), matches, now, false);
    }

    public static Waiting calculate(Context context, List<Interval> matches, LocalDateTime now) {
        return calculate(context, matches, now, true);
    }

    private static Waiting calculate(Context context, List<Interval> matches, LocalDateTime now, boolean initial) {
        var pauses = new ArrayList<Pause>();
        var horizon = context.finishedAt() == null || context.finishedAt().isAfter(now) ? now : context.finishedAt();
        var finished = matches.stream().filter(m -> m.completed() != null)
                .sorted(Comparator.comparing(Interval::completed)).toList();
        if (initial) pauses.add(first(context, matches, horizon));
        for (var previous : finished) {
            if (previous.terminal()) continue;
            var next = matches.stream().filter(m -> m.id() != previous.id() && m.started() != null
                            && !m.started().isBefore(previous.completed()))
                    .min(Comparator.comparing(Interval::started));
            boolean unknownStart = matches.stream().anyMatch(m -> m.finished() && m.started() == null && m.completed() == null)
                    || finished.stream().anyMatch(m -> m.id() != previous.id() && m.started() == null
                    && m.completed().isAfter(previous.completed())
                    && (next.isEmpty() || !m.completed().isAfter(next.orElseThrow().started())));
            boolean unknownEnd = next.isEmpty() && !context.eligible() && context.finishedAt() == null;
            var until = next.map(Interval::started).orElse(horizon);
            boolean current = next.isEmpty() && !unknownStart && context.eligible() && context.finishedAt() == null;
            pauses.add(new Pause(previous.id(), next.map(Interval::id).orElse(null), previous.stage(),
                    next.map(Interval::stage).orElse("NEXT"), previous.completed(),
                    current || unknownStart || unknownEnd ? null : until,
                    unknownStart || unknownEnd ? null : seconds(previous.completed(), until), current));
        }
        var current = pauses.stream().filter(Pause::current).reduce((a, b) -> b);
        long total = pauses.stream().map(Pause::seconds).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        long maximum = pauses.stream().map(Pause::seconds).filter(Objects::nonNull).mapToLong(Long::longValue).max().orElse(0);
        boolean playing = matches.stream().anyMatch(m -> m.started() != null && !m.finished());
        boolean terminal = !context.eligible() || context.finishedAt() != null || matches.stream().anyMatch(m -> m.finished() && m.terminal());
        String state = terminal ? "finished" : playing ? "playing" : !context.attended() && matches.stream().noneMatch(m -> m.started() != null || m.finished()) ? "not_arrived"
                : initial && matches.stream().noneMatch(m -> m.started() != null || m.finished()) && context.plannedStart() != null && now.isBefore(context.plannedStart()) ? "before_start"
                : current.isPresent() ? "waiting" : "unknown";
        return new Waiting(current.map(Pause::seconds).orElse(null), maximum, total,
                current.map(Pause::since).orElse(null), initial ? pauses.get(0).seconds() : null,
                pauses.stream().allMatch(p -> p.seconds() != null) && matches.stream().noneMatch(m -> m.finished() && m.completed() == null), state, List.copyOf(pauses));
    }

    private static Pause first(Context context, List<Interval> matches, LocalDateTime now) {
        var first = matches.stream().filter(m -> m.started() != null).min(Comparator.comparing(Interval::started));
        boolean unknownFirst = matches.stream().anyMatch(m -> m.started() == null && m.finished()
                && (m.completed() == null || first.isEmpty() || !m.completed().isAfter(first.orElseThrow().started())));
        LocalDateTime since = context.readyAt() == null || context.plannedStart() == null ? null
                : context.readyAt().isAfter(context.plannedStart()) ? context.readyAt() : context.plannedStart();
        boolean current = first.isEmpty() && !unknownFirst && since != null && !now.isBefore(since)
                && context.attended() && context.eligible() && context.finishedAt() == null;
        var until = first.map(Interval::started).orElse(context.finishedAt());
        Long duration = since == null || unknownFirst || (first.isEmpty() && !context.eligible() && context.finishedAt() == null) ? null
                : until != null ? Long.valueOf(seconds(since, until)) : current ? Long.valueOf(seconds(since, now)) : null;
        return new Pause(null, first.map(Interval::id).orElse(null), "ARRIVAL",
                first.map(Interval::stage).orElse("QUALIFICATION"), since, until, duration, current);
    }

    private static long seconds(LocalDateTime from, LocalDateTime to) {
        return Math.max(0, Duration.between(from, to).getSeconds());
    }
}
