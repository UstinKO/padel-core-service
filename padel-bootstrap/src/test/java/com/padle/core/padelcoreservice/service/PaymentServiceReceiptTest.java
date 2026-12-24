package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.Payments.Details;
import com.padle.core.application.registration.Payments.Entry;
import com.padle.core.application.tournament.TournamentCard;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentServiceReceiptTest {
    private final Payments repository = mock(Payments.class);
    private final PairRegistrations registrations = mock(PairRegistrations.class);
    private final ManualPaymentCommands commands = spy(new ManualPaymentCommands(repository, registrations, null, null));
    private final TournamentCard tournament = mock(TournamentCard.class);
    private final PairRegistration row = PairRegistration.builder().id(100L).tournament(tournament)
            .attended(true).participationConfirmed(true).build();
    private final Confirmation decision = new Confirmation(new BigDecimal("1000.00"), "ARS", PaymentMethod.BANK_TRANSFER);
    @org.junit.jupiter.api.BeforeEach void setup() {
        when(registrations.find(100L)).thenReturn(Optional.of(row));
    }
    private Entry payment(PaymentStatus state) {
        return payment(state, decision.amount(), LocalDateTime.now());
    }

    private Entry payment(PaymentStatus state, BigDecimal amount, LocalDateTime createdAt) {
        var details = Details.builder().amount(amount).currency(decision.currency()).status(state)
                .paymentMethod(decision.method()).build();
        return new Entry(200L, row.getId(), 10L, "Jugador", "Torneo", null, true, createdAt, details);
    }
    @Test void anAlreadyPaidMatchingPaymentIsLinkedWithoutAnotherLedgerWrite() {
        when(repository.forRegistration(100L)).thenReturn(List.of(payment(PaymentStatus.PAID)));
        assertThat(commands.confirmReceipt(100,decision,1)).isEqualTo(200);
        verify(commands,never()).save(anyLong(),anyList(),anyLong());
        verify(repository, never()).create(anyLong(), any(), any(), any());
        verify(repository, never()).update(anyLong(), any());
    }
    @Test void conflictingPaidRefundedAndHistoricalPaymentsRequireManualReconciliation() {
        var paid = payment(PaymentStatus.PAID, new BigDecimal("2000"), LocalDateTime.now());
        when(repository.forRegistration(100L)).thenReturn(List.of(paid));
        assertThatThrownBy(() -> commands.confirmReceipt(100,decision,1)).isInstanceOf(ManualPaymentCommands.ReceiptPaymentConflict.class);
        when(repository.forRegistration(100L)).thenReturn(List.of(payment(PaymentStatus.REFUNDED)));
        assertThatThrownBy(() -> commands.confirmReceipt(100,decision,1)).isInstanceOf(ManualPaymentCommands.ReceiptPaymentConflict.class);
        var historical = payment(PaymentStatus.PENDING, decision.amount(), LocalDateTime.now().minusDays(2));
        row.setCancellationDate(LocalDateTime.now().minusDays(1));
        when(repository.forRegistration(100L)).thenReturn(List.of(historical));
        assertThatThrownBy(() -> commands.confirmReceipt(100,decision,1)).hasMessage("RECEIPT_PAYMENT_CONFLICT");
    }
    @Test void aNewPaymentUsesExistingManualSaveWithoutResettingAttendanceOrParticipation() {
        when(tournament.id()).thenReturn(10L);
        when(repository.forRegistration(100L)).thenReturn(List.of(), List.of(payment(PaymentStatus.PAID)));
        doNothing().when(commands).save(anyLong(),anyList(),anyLong());
        assertThat(commands.confirmReceipt(100,decision,1)).isEqualTo(200);
        @SuppressWarnings("unchecked") ArgumentCaptor<List<ManualPaymentCommands.Update>> updates = ArgumentCaptor.forClass(List.class);
        verify(commands).save(eq(10L),updates.capture(),eq(1L));
        assertThat(updates.getValue()).singleElement().satisfies(dto -> {
            assertThat(dto.paymentStatus()).isEqualTo(PaymentStatus.PAID);
            assertThat(dto.currency()).isEqualTo("ARS");
            assertThat(dto.attended()).isTrue();
            assertThat(dto.participationConfirmed()).isTrue();
        });
    }
}
