package com.padle.core.integrations.marketing;

import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.application.registration.MarketingEvents;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MetaProperties.class)
public class MetaIntegrationConfiguration {
    @Bean
    MetaBrowserSettings metaBrowserSettings(MetaProperties properties) {
        return new MetaBrowserSettings(properties.browserEnabled(), properties.pixelId(), properties.testMode());
    }

    @Bean
    MetaDeliveryJob metaDeliveryJob(MetaProperties properties, MarketingEvents events, ObjectMapper json) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        return new MetaDeliveryJob(properties, events, new MetaCapiClient(json, properties, http));
    }
}
