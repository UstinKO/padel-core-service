package com.padle.core.application.marketing;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.transaction.annotation.Transactional;

public class AttributionVisits implements MarketingAttribution {
    private final MetaAttribution visitors;
    private final InternalAttribution internal;
    private final Function<Touch, String> encode;

    public AttributionVisits(MetaAttribution visitors, InternalAttribution internal, Function<Touch, String> encode) {
        this.visitors = visitors;
        this.internal = internal;
        this.encode = encode;
    }

    @Transactional
    public Optional<Identity> captureMeta(UUID id, Capture capture) {
        if (!visitors.registerAndLock(id)) {
            return Optional.empty();
        }
        Utm utm = Optional.ofNullable(capture.utm()).orElse(new Utm(null, null, null, null, null)).sanitized();
        Optional<String> click = Optional.ofNullable(capture.fbclid())
                .filter(value -> value.matches("[A-Za-z0-9_-]{1,200}"));
        String touch = utm.present() || click.isPresent() ? encode.apply(new Touch(utm, Instant.now())) : null;
        String fbc = click.map(value -> "fb.1." + Instant.now().toEpochMilli() + "." + value).orElse(null);
        String fbp = Optional.ofNullable(capture.fbp())
                .filter(value -> value.matches("fb\\.[0-9]+\\.[0-9]{10,16}\\.[A-Za-z0-9_-]{1,80}"))
                .orElse(null);
        String storedFbc = visitors.recordVisit(id, touch, fbc, fbp);
        return Optional.of(new Identity(MetaExternalId.forVisitor(id), storedFbc));
    }

    @Transactional
    public long captureInternal(UUID id, Capture capture, Optional<Long> playerId) {
        internal.register(id);
        var utm = Optional.ofNullable(capture.utm())
                .orElse(new Utm("", "", "", "", "")).sanitized();
        if (utm.present()) {
            String touch = encode.apply(new Touch(utm, Instant.now()));
            internal.recordTouch(id, touch);
        }
        playerId.ifPresent(player -> internal.bind(id, player));
        return internal.remainingSeconds(id);
    }
}
