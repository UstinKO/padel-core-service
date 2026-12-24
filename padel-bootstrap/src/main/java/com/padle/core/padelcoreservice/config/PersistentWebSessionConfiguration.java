package com.padle.core.padelcoreservice.config;

import com.padle.core.padelcoreservice.security.AdminSessionCookieSerializer;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.security.persistent-web-sessions", havingValue = "true")
public class PersistentWebSessionConfiguration {
    @Bean
    public Clock adminSessionClock() {
        return Clock.systemUTC();
    }

    @Bean
    public CookieSerializer cookieSerializer(Clock adminSessionClock) {
        return new AdminSessionCookieSerializer(adminSessionClock);
    }
}
