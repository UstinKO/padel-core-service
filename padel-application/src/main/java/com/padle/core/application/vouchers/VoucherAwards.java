package com.padle.core.application.vouchers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.UUID;

public final class VoucherAwards {
    private VoucherAwards() {}

    public enum Kind { VOUCHER, CASH, OTHER, NONE }
    public enum Basis { TEAM, PERSON }
    public enum Action { ISSUE, VOID, USED, CORRECT }
    public enum Failure { UNFINISHED, AMBIGUOUS, TEMPLATE_DENIED, INVALID, STALE, ISSUED, NOT_FOUND }

    public static final class Rejected extends RuntimeException {
        public final Failure reason;
        public Rejected(Failure reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    public record Winner(String slot, Long playerId, int place, String name, String language) {}
    public record Podium(long tournament, String name, String category, String club, LocalDate date,
                         String zone, long revision, List<Winner> winners) {}
    public record Prize(Kind kind, Basis basis, BigDecimal amount, String extra) {}
    public record Draft(Prize first, Prize second, LocalDate expires, List<String> languages) {}
    public record Line(Winner winner, BigDecimal amount, String language, boolean remainder) {}
    public record Preview(Podium podium, Draft prizes, LocalDate issued, LocalDate expires, List<Line> lines, BigDecimal total) {}
    public record Confirmation(Draft draft, String version, UUID request, boolean replace) {}
    public record Document(UUID code, UUID request, Preview snapshot, Line line, String terms, String template,
                           UUID replaces, String instructions) {
        public Document(UUID code, UUID request, Preview snapshot, Line line, String terms, String template) {
            this(code, request, snapshot, line, terms, template, null, null);
        }

        public String orderingText() {
            return instructions == null || instructions.isBlank() ? terms : instructions;
        }
    }
    public record Entry(Document document, boolean revoked, boolean used, int revision) {}
    public record Change(Action action, int revision, LocalDate date, String reason) {}
    public record Audit(UUID code, long actor, Action action, LocalDate date, String reason, String recorded) {}

    public static Preview calculate(Podium podium, Draft draft, LocalDate today) {
        var winners = podium.winners();
        require(draft != null && draft.expires() != null && draft.expires().isAfter(today)
                && draft.languages() != null && draft.languages().size() == winners.size(), Failure.INVALID);
        int count = winners.size() / 2;
        require(count == 1 || count == 2, Failure.AMBIGUOUS);
        var lines = IntStream.range(0, winners.size()).mapToObj(index -> {
            var winner = winners.get(index);
            var prize = winner.place() == 1 ? draft.first() : draft.second();
            var language = draft.languages().get(index);
            require(language != null && Set.of("ru", "es", "en").contains(language), Failure.INVALID);
            return split(winner, prize, count, index % count, language);
        }).flatMap(Optional::stream).toList();
        return new Preview(podium, draft, today, draft.expires(), lines,
                lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static Optional<Line> split(Winner winner, Prize prize, int count, int index, String language) {
        require(prize != null && prize.kind() != null && prize.basis() != null
                && (prize.extra() == null || prize.extra().length() <= 160), Failure.INVALID);
        if (prize.kind() == Kind.NONE || prize.kind() == Kind.OTHER) return Optional.empty();
        var amount = prize.amount();
        require(amount != null && amount.signum() > 0 && amount.scale() <= 2
                && amount.precision() - amount.scale() <= 12, Failure.INVALID);
        if (prize.kind() == Kind.CASH) return Optional.empty();
        int divisor = prize.basis() == Basis.TEAM ? count : 1;
        var part = amount.divide(BigDecimal.valueOf(divisor), 2, RoundingMode.DOWN);
        require(part.signum() > 0, Failure.INVALID);
        var left = amount.subtract(part.multiply(BigDecimal.valueOf(divisor)));
        boolean remainder = index == 0 && left.signum() > 0;
        return Optional.of(new Line(winner, remainder ? part.add(left) : part, language, remainder));
    }

    public static Optional<LocalDate> reminder(LocalDate issued, LocalDate expires) {
        return Optional.of(expires.minusMonths(1))
                .filter(date -> expires.isAfter(issued.plusMonths(1)) && date.isAfter(issued));
    }

    static void require(boolean ok, Failure reason) {
        if (!ok) throw new Rejected(reason);
    }
}
