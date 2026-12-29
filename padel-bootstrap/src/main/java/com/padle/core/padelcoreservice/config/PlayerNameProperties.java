package com.padle.core.padelcoreservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.players.latin-names")
public record PlayerNameProperties(boolean enabled) {}
