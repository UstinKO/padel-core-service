package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// Классификация серьёзности Telegram-алерта на регистрации — бизнес-исключение
// TournamentService vs непредвиденная ошибка. Чистая функция, без Spring-контекста.
class IndividualRegistrationWebAdapterTest {

    @Test
    void isBusinessRegistrationError_excepcionesDeNegocioConocidas_sonErrorDeNegocio() {
        assertThat(IndividualRegistrationWebAdapter.isBusinessRegistrationError(
                new TournamentRegistrationException("Ya estás registrado en este torneo"))).isTrue();
        assertThat(IndividualRegistrationWebAdapter.isBusinessRegistrationError(
                new InvalidStateException("Tournament is not active"))).isTrue();
        assertThat(IndividualRegistrationWebAdapter.isBusinessRegistrationError(
                new ResourceNotFoundException("Registro no encontrado"))).isTrue();
    }

    @Test
    void isBusinessRegistrationError_excepcionImprevista_noEsErrorDeNegocio() {
        assertThat(IndividualRegistrationWebAdapter.isBusinessRegistrationError(new NullPointerException())).isFalse();
        assertThat(IndividualRegistrationWebAdapter.isBusinessRegistrationError(new RuntimeException("boom"))).isFalse();
    }
}
