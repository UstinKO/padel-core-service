package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.padelcoreservice.config.PlayerNameProperties;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfiguredPlayerNamePolicyTest {
    @Test
    void nameErrorIsNotTranslatedIntoDatabaseFailure() {
        var error = new PlayerNameException("nombre", "Use Latin letters");
        assertThat(org.springframework.orm.jpa.EntityManagerFactoryUtils.convertJpaAccessExceptionIfPossible(error))
                .isNull();
    }

    private ConfiguredPlayerNamePolicy policy(boolean enabled) {
        var messages = new StaticMessageSource();
        messages.addMessage("player.name.latin.nombre", Locale.ROOT, "First name must be Latin");
        messages.addMessage("player.name.latin.apellido", Locale.ROOT, "Last name must be Latin");
        return new ConfiguredPlayerNamePolicy(new PlayerNameProperties(enabled), messages);
    }

    @Test
    void oldProfileCanKeepItsNamesWhileSavingOtherFields() {
        var names = policy(true).change(" Иван ", "Иванов", "Иван", "Иванов");
        assertThat(names.firstName()).isEqualTo(" Иван ");
        assertThat(names.lastName()).isEqualTo("Иванов");
    }

    @Test
    void newNameIsCheckedAndOldLastNameMayRemainUntilMigration() {
        assertThat(policy(true).change("Иван", "Иванов", "Ivan", "Иванов").firstName()).isEqualTo("Ivan");
        LocaleContextHolder.setLocale(Locale.ROOT);
        try {
            assertThatThrownBy(() -> policy(true).change("Иван", "Иванов", "Пётр", "Иванов"))
                    .isInstanceOf(PlayerNameException.class).hasMessage("First name must be Latin")
                    .satisfies(error -> assertThat(((PlayerNameException) error).field()).isEqualTo("nombre"));
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    void disabledPolicyPreservesPreviousBehaviorAndEnabledPolicyNormalizesUnicode() {
        assertThat(policy(false).create("Иван", "Иванов").firstName()).isEqualTo("Иван");
        assertThat(policy(true).create("Jose\u0301", "Pen\u0303a").lastName()).isEqualTo("Peña");
    }
}
