package com.padle.core.application.vouchers;

import java.time.LocalDate;

import static com.padle.core.application.vouchers.VoucherAwards.*;

public final class VoucherReminder {
    private VoucherReminder() {}

    public enum Outcome { PENDING, FAILED, SENT, UNKNOWN }
    public enum Next { SKIP, TELEGRAM, EMAIL, UNDELIVERABLE, RECONCILE }

    public static Next next(Entry entry, LocalDate today, boolean privateBotAllowed,
                            boolean emailAllowed, Outcome bot, Outcome email) {
        var document = entry.document();
        var snapshot = document.snapshot();
        var due = reminder(snapshot.issued(), snapshot.expires());
        if (entry.used() || entry.revoked() || today.isAfter(snapshot.expires())
                || due.filter(date -> !date.isAfter(today)).isEmpty()
                || bot == Outcome.SENT || email == Outcome.SENT) return Next.SKIP;
        if (bot == Outcome.UNKNOWN || email == Outcome.UNKNOWN) return Next.RECONCILE;
        if (document.line().winner().playerId() == null) return Next.UNDELIVERABLE;
        if (privateBotAllowed && bot == Outcome.PENDING && email == Outcome.PENDING) return Next.TELEGRAM;
        if (emailAllowed && email == Outcome.PENDING) return Next.EMAIL;
        return Next.UNDELIVERABLE;
    }
}
