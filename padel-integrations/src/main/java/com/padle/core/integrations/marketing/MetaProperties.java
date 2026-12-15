package com.padle.core.integrations.marketing;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.analytics.meta")
record MetaProperties(boolean enabled, String pixelId, String accessToken,
                      String apiVersion, boolean testMode, String testEventCode) {
    boolean browserEnabled() {
        return enabled && pixelId != null && pixelId.matches("[0-9]{5,30}");
    }

    boolean serverEnabled() {
        return browserEnabled() && accessToken != null && !accessToken.isBlank()
                && apiVersion != null && apiVersion.matches("v[0-9]{1,3}\\.[0-9]{1,2}")
                && (!testMode || testEventCode != null && !testEventCode.isBlank());
    }

    @Override
    public String toString() {
        return "MetaProperties[enabled=" + enabled + ", testMode=" + testMode + "]";
    }
}
