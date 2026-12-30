package com.padle.core.application.vouchers;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface VoucherLog {
    enum Purpose { DOCUMENT, REMINDER, WHATSAPP }
    enum Channel { TELEGRAM, EMAIL, WHATSAPP, NONE }
    enum State { SENT, UNKNOWN, FAILED, FALLBACK, UNDELIVERABLE, PREPARED, SKIPPED }
    record Due(long tournament, UUID code) {}
    record Attempt(UUID code, Purpose purpose, Channel channel, State state, UUID request,
                   Long actor, OffsetDateTime started, OffsetDateTime retryAt) {}

    boolean permitted(long player, String email);
    List<Due> due(OffsetDateTime now);
    List<Attempt> list(long tournament);
    void start(UUID code, Purpose purpose, Channel channel, UUID request, Long actor);
    void finish(UUID request, State state, Long messageId, OffsetDateTime retryAt);
}
