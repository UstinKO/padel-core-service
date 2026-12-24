package com.padle.core.padelcoreservice.config;

import com.padle.core.application.identity.AvailablePlayerPhone;
import com.padle.core.application.identity.LegacyPlayerProfileEditor;
import com.padle.core.application.identity.PlayerAccountRules;
import com.padle.core.application.identity.PlayerContactService;
import com.padle.core.application.identity.PlayerProfiles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
@Import({LegacyPlayerProfileEditor.class, PlayerContactService.class})
class PlayerAccountConfiguration {
    @Bean
    PlayerAccountRules playerAccountRules(PlayerProfiles profiles, AvailablePlayerPhone phone, PasswordEncoder passwords) {
        return new PlayerAccountRules(profiles, phone, new PlayerAccountRules.Passwords() {
            public boolean matches(String plain, String encoded) {
                return passwords.matches(plain, encoded);
            }

            public String encode(String plain) {
                return passwords.encode(plain);
            }
        });
    }
}
