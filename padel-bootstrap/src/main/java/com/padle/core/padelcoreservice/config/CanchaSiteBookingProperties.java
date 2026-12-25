package com.padle.core.padelcoreservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("cancha.booking.web")
public record CanchaSiteBookingProperties(@DefaultValue("false") boolean enabled) {
    @Configuration
    @EnableConfigurationProperties(CanchaSiteBookingProperties.class)
    static class Registration { }
}
