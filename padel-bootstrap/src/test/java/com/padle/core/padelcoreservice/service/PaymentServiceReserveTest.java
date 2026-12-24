package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import com.padle.core.padelcoreservice.mapper.PaymentMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Страница «Оплаты и посещаемость» включает и резервные (WAITLIST) пары.
 */
class PaymentServiceReserveTest {

    private final PairRegistrations registrations = mock(PairRegistrations.class);
    private final Payments payments = mock(Payments.class);

    private final PaymentService paymentService = new PaymentService(
            payments, registrations, Mappers.getMapper(PaymentMapper.class), null, null);

    @Test
    void getPaymentManagementData_incluyeParejaEnReservaConFlagIsReserve() {
        var tournament = mock(TournamentCard.class);
        var fields = mock(TournamentCard.Fields.class);
        when(tournament.fields()).thenReturn(fields);
        when(fields.modalidad()).thenReturn(Modalidad.DOBLES);
        var mainPlayer = player(10L, "Juan", "Perez");
        var confirmedPlayer = player(20L, "Ana", "Gomez");
        var reservePlayer = player(30L, "Luis", "Diaz");

        PairRegistration confirmed = PairRegistration.builder()
                .id(100L).tournament(tournament).player(confirmedPlayer)
                .status(RegistrationStatus.CONFIRMED).position(1)
                .isDoubleRegistration(true).mainPlayerId(20L)
                .build();
        PairRegistration reserve = PairRegistration.builder()
                .id(200L).tournament(tournament).player(reservePlayer)
                .status(RegistrationStatus.WAITLIST).waitlistPosition(1)
                .isDoubleRegistration(true).mainPlayerId(30L)
                .build();
        PairRegistration cancelled = PairRegistration.builder()
                .id(300L).tournament(tournament).player(mainPlayer)
                .status(RegistrationStatus.CANCELLED)
                .isDoubleRegistration(true).mainPlayerId(10L)
                .build();

        when(registrations.orderedRoster(1L))
                .thenReturn(List.of(confirmed, reserve, cancelled));
        when(payments.forTournament(1L)).thenReturn(List.of());

        List<PaymentManagementViewDto> result = paymentService.getPaymentManagementData(1L);

        assertThat(result).hasSize(2); // CANCELLED по-прежнему исключена — не часть этого фикса
        PaymentManagementViewDto confirmedDto = result.stream()
                .filter(r -> r.getPlayerId().equals(20L)).findFirst().orElseThrow();
        PaymentManagementViewDto reserveDto = result.stream()
                .filter(r -> r.getPlayerId().equals(30L)).findFirst().orElseThrow();

        assertThat(confirmedDto.isReserve()).isFalse();
        assertThat(reserveDto.isReserve()).isTrue();
        assertThat(reserveDto.getWaitlistPosition()).isEqualTo(1);
    }

    private Profile player(long id, String first, String last) {
        return new Profile(id, first, last, null, null, null, null, null,
                false, null, true, true, null, null, null);
    }
}
