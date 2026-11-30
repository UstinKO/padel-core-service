package com.padle.core.application.registration;

import java.util.Locale;
import java.util.UUID;

public final class PartnerActionTokens {
    private PartnerActionTokens() {}

    public static String generate() {
        return "PAT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
    }
}
