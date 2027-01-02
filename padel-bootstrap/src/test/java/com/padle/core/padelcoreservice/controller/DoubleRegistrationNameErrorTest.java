package com.padle.core.padelcoreservice.controller;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.persistence.identity.PlayerPadel;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

import java.util.Optional;
import java.util.Set;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.principal;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DoubleRegistrationNameErrorTest {
    @Test
    void partnerRegistrationAndAdditionKeepFieldErrorForTheSharedHandler() {
        var registrations = mock(DoubleTournamentRegistrationService.class);
        var tournaments = mock(TournamentService.class);
        var validator = mock(Validator.class);
        var controller = new DoubleTournamentRegistrationController(registrations, tournaments, validator, mock(MessageSource.class));
        var partner = new PartnerRegistrationDto();
        partner.setNombre("Ivаn");
        partner.setApellido("Ivanov");
        var player = principal(PlayerPadel.builder().id(42L).email("fixture@example.com").activo(true).build());
        when(validator.validate(any(), any(Class[].class))).thenReturn(Set.of());
        when(tournaments.getTournamentDtoById(7L)).thenReturn(Optional.of(new TournamentDto()));
        var error = new PlayerNameException("nombre", "Use Latin letters");
        when(registrations.registerForDoubleTournament(any(), eq(42L), same(partner))).thenThrow(error);
        when(registrations.addPartnerToSoloRegistration(7L, 42L, partner)).thenThrow(error);
        assertThatThrownBy(() -> controller.registerForDoubleTournament(7L, partner, player)).isSameAs(error);
        assertThatThrownBy(() -> controller.addPartnerToSoloRegistration(7L, partner, player)).isSameAs(error);
    }
}
