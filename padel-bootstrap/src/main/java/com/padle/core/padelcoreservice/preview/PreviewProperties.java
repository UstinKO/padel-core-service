package com.padle.core.padelcoreservice.preview;

import com.padle.core.web.preview.PreviewRevision;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.preview")
public record PreviewProperties(UUID instanceId, String revision, String fixturePassword) implements PreviewRevision { }
