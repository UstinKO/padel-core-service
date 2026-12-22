package com.padle.core.application.identity;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlayerNameRulesTest {
    @ParameterizedTest
    @ValueSource(strings = {"José", "Peña", "Anne-Marie", "O'Connor", "D’Angelo", "M.", "João", "Jose\u0301", "A\u0308", "Van der Meer"})
    void acceptsLatinNamesWithoutLosingAccents(String value) {
        assertThat(PlayerNameRules.latin(value)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Иван", "Ivan Иванов", "Ivаn", "Αλέξανδρος", "李", "John1", "John😀", ".", "\u0301Ana", "Ana\nMaria"})
    void rejectsOtherScriptsMixedLettersAndNonNameCharacters(String value) {
        assertThat(PlayerNameRules.latin(value)).isFalse();
    }

    @Test
    void normalizesUnicodeButLeavesRequiredAndLengthChecksToTheCallingContract() {
        assertThat(PlayerNameRules.normalize("Jose\u0301")).isEqualTo("José");
        assertThat(PlayerNameRules.normalize("McDONALD")).isEqualTo("McDONALD");
        assertThat(PlayerNameRules.latin("")).isTrue();
    }
}
