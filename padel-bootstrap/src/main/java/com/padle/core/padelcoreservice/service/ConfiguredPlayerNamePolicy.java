package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.identity.PlayerNameRules;
import com.padle.core.padelcoreservice.config.PlayerNameProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(PlayerNameProperties.class)
public class ConfiguredPlayerNamePolicy implements PlayerNamePolicy {
    private final PlayerNameProperties properties;
    private final MessageSource messages;

    @Override
    public boolean enabled() {
        return properties.enabled();
    }

    @Override
    public Names create(String firstName, String lastName) {
        return new Names(checked(firstName, "nombre"), checked(lastName, "apellido"));
    }

    @Override
    public Names change(String savedFirstName, String savedLastName, String firstName, String lastName) {
        if (!enabled()) {
            return new Names(firstName, lastName);
        }
        return new Names(same(savedFirstName, firstName) ? savedFirstName : checked(firstName, "nombre"),
                same(savedLastName, lastName) ? savedLastName : checked(lastName, "apellido"));
    }

    private boolean same(String saved, String input) {
        return Objects.equals(canonical(saved), canonical(input));
    }

    private String canonical(String value) {
        return value == null ? value : PlayerNameRules.normalize(value).strip();
    }

    private String checked(String value, String field) {
        if (!enabled()) {
            return value;
        }
        var normalized = PlayerNameRules.normalize(value);
        if (!PlayerNameRules.latin(normalized)) {
            throw new PlayerNameException(field, messages.getMessage("player.name.latin." + field,
                    null, LocaleContextHolder.getLocale()));
        }
        return normalized;
    }
}
