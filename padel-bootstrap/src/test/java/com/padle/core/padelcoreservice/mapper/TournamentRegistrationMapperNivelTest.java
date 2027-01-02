package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.persistence.identity.PlayerProfileMapperImpl;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapperImpl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Уровень игрока/партнёра (PlayerPadel.nivelJugador) должен попадать
 * в TournamentRegistrationDto — модель, которую bracket/Cancha Abierta
 * передают в публичный шаблон списка участников.
 */
class TournamentRegistrationMapperNivelTest {

    private final LegacyTournamentRegistrationMapper mapper = new LegacyTournamentRegistrationMapper(
            new RegistrationSnapshotMapperImpl(new PlayerProfileMapperImpl()), new TournamentRegistrationMapperImpl());

    @Test
    void toDto_jugadorConNivel_mapeaPlayerNivel() {
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C6).build();
        TournamentRegistration registration = TournamentRegistration.builder()
                .id(10L)
                .tournament(Tournament.builder().id(100L).build())
                .player(player)
                .status(RegistrationStatus.CONFIRMED)
                .build();

        TournamentRegistrationDto dto = mapper.toDto(registration);

        assertThat(dto.getPlayerNivel()).isEqualTo(Nivel.C6);
    }

    @Test
    void toDto_jugadorSinNivel_playerNivelEsNull() {
        // PlayerPadel.nivelJugador — NOT NULL в БД: "уровень не указан" кодируется
        // как Nivel.SIN_ESPECIFICAR, а не как Java null.
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.SIN_ESPECIFICAR).build();
        TournamentRegistration registration = TournamentRegistration.builder()
                .id(10L)
                .tournament(Tournament.builder().id(100L).build())
                .player(player)
                .status(RegistrationStatus.CONFIRMED)
                .build();

        TournamentRegistrationDto dto = mapper.toDto(registration);

        assertThat(dto.getPlayerNivel()).isNull();
    }

    @Test
    void toDto_conPartnerConfirmado_mapeaPartnerNivel() {
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C6).build();
        PlayerPadel partner = PlayerPadel.builder().id(2L).nombre("Ana").apellido("Gomez")
                .nivelJugador(Nivel.D7).build();
        TournamentRegistration registration = TournamentRegistration.builder()
                .id(10L)
                .tournament(Tournament.builder().id(100L).build())
                .player(player)
                .partner(partner)
                .isDoubleRegistration(true)
                .status(RegistrationStatus.CONFIRMED)
                .build();

        TournamentRegistrationDto dto = mapper.toDto(registration);

        assertThat(dto.getPartnerNivel()).isEqualTo(Nivel.D7);
    }

    @Test
    void toDto_sinPartnerConfirmado_partnerNivelEsNull() {
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C6).build();
        TournamentRegistration registration = TournamentRegistration.builder()
                .id(10L)
                .tournament(Tournament.builder().id(100L).build())
                .player(player)
                .isDoubleRegistration(true)
                .status(RegistrationStatus.PAIR_REGISTERED)
                .build();

        TournamentRegistrationDto dto = mapper.toDto(registration);

        assertThat(dto.getPartnerNivel()).isNull();
    }
}
