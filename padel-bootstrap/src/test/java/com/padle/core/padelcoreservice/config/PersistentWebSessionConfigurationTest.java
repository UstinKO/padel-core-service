package com.padle.core.padelcoreservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import static org.assertj.core.api.Assertions.assertThat;

class PersistentWebSessionConfigurationTest {
    @Test
    void productionYamlEnablesSessionsAndPreservesRegistrationSecurity() throws Exception {
        var sources = new YamlPropertySourceLoader().load("prod", new ClassPathResource("application-prod.yml"));
        assertThat(sources).hasSize(1);
        var source = sources.get(0);
        assertThat(source.getProperty("app.security.persistent-web-sessions")).isEqualTo(true);
        assertThat(source.getProperty("app.security.registration.require-email-verification")).isEqualTo(true);
        assertThat(source.getProperty("app.security.registration.honeypot-enabled")).isEqualTo(true);
    }
}
