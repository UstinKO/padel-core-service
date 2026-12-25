package com.padle.core.application.marketing;

import java.time.Instant;

public interface MarketingAttribution {
    public record Utm(String source, String medium, String campaign, String content, String term) {
        public Utm sanitized() {
            return new Utm(campaignLabel(source), campaignLabel(medium),
                    campaignLabel(campaign), campaignLabel(content),
                    campaignLabel(term));
        }

        public boolean present() {
            return !source.isBlank() || !medium.isBlank() || !campaign.isBlank() || !content.isBlank() || !term.isBlank();
        }
    }

    public record Capture(Utm utm, String fbclid, String path, String fbp) { }
    public record Identity(String externalId, String fbc) { }
    public record Touch(Utm utm, Instant capturedAt) { }

    public static String campaignLabel(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,100}") ? value : "";
    }

}
