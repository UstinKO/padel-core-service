package com.padle.core.padelcoreservice.vouchers;

import com.padle.core.application.conduct.history.ConductSnapshots;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentAccessLookup;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.vouchers.VoucherPodium;
import com.padle.core.application.vouchers.VoucherService;
import com.padle.core.application.vouchers.VoucherStore;
import com.padle.core.integrations.vouchers.VoucherPng;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VoucherServiceTest {
    private final VoucherStore store = mock(VoucherStore.class);
    private final VoucherPodium source = mock(VoucherPodium.class);
    private final ConductSnapshots locks = mock(ConductSnapshots.class);
    private final TournamentAccessLookup access = mock(TournamentAccessLookup.class);
    private final Clock clock = Clock.fixed(Instant.parse("2027-02-01T01:15:00Z"), ZoneOffset.UTC);
    private final Prize prize = new Prize(Kind.VOUCHER, Basis.PERSON, BigDecimal.TEN, "");
    private final Draft draft = new Draft(prize, prize, LocalDate.of(2027, 4, 30), List.of("ru", "es"));

    private Podium podium(long revision) {
        return new Podium(5, "C7", "C7", "Club", LocalDate.of(2027, 1, 31), "America/Argentina/Buenos_Aires",
                revision, List.of(new Winner("p1", 1L, 1, "Игрок Один", "ru"), new Winner("p2", 2L, 2, "José Álvarez", "es")));
    }

    private VoucherService service() {
        when(access.findTournament(5L)).thenReturn(Optional.of(new TournamentAccessContext(5L, 7L, 8L)));
        when(locks.lockTournament(5)).thenReturn(Optional.of(TournamentType.AMERICANO));
        when(source.read(5)).thenReturn(podium(2));
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("i18n/messages");
        messages.setDefaultEncoding("UTF-8");
        return new VoucherService(source, store, new VoucherPng(messages), locks, access, id -> id == 7, clock);
    }

    @Test
    void previewProducesOnlyImagesAndRejectsChangedResult() {
        var service = service();
        var context = service.context(5);
        assertThat(context.expires()).isEqualTo("2027-04-30");
        var review = service.review(5, draft);
        assertThat(review.images()).hasSize(2);
        assertThat(review.images().get(0)).startsWith((byte) 137, (byte) 80, (byte) 78, (byte) 71);
        verifyNoInteractions(store);
        when(source.read(5)).thenReturn(podium(3));
        var confirm = new Confirmation(draft, review.version(), UUID.randomUUID(), false);
        assertThatThrownBy(() -> service.issue(5, 7, confirm)).hasMessage("STALE");
        verify(store, never()).insert(any(), any(), any());
    }

    @Test
    void sameRequestReturnsExistingRegisterButNewRequestCannotDuplicate() {
        var service = service();
        var review = service.review(5, draft);
        var request = UUID.randomUUID();
        var confirm = new Confirmation(draft, review.version(), request, false);
        service.issue(5, 7, confirm);
        var document = new Document(UUID.randomUUID(), request, review.preview(), review.preview().lines().get(0), "", "v1");
        when(store.list(5)).thenReturn(List.of(new Entry(document, false, false, 1)));
        service.issue(5, 7, confirm);
        var duplicate = new Confirmation(draft, review.version(), UUID.randomUUID(), false);
        assertThatThrownBy(() -> service.issue(5, 7, duplicate)).hasMessage("ISSUED");
        verify(store, times(2)).insert(any(), any(), eq(Optional.of(LocalDate.of(2027, 3, 30))));
        verify(store, times(2)).record(any(), eq(7L), any());
    }

    @Test
    void sameVenueDoesNotGrantTemplate() {
        var service = service();
        when(access.findTournament(5L)).thenReturn(Optional.of(new TournamentAccessContext(5L, 11L, 8L)));
        assertThatThrownBy(() -> service.review(5, draft)).hasMessage("TEMPLATE_DENIED");
        verifyNoInteractions(store);
    }

    @Test
    void replacementPreservesOtherAwardAndRechecksSource() {
        var service = service();
        var snapshot = service.review(5, draft).preview();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), batch = UUID.randomUUID();
        var original = new Document(first, batch, snapshot, snapshot.lines().get(0), "", "v1");
        var other = new Document(second, batch, snapshot, snapshot.lines().get(1), "", "v1");
        var revoked = new Entry(original, true, false, 2);
        var active = new Entry(other, false, false, 1);
        when(store.list(5)).thenReturn(List.of(active, revoked));
        assertThatThrownBy(() -> service.reviewReplacement(5, second, draft)).hasMessage("STALE");
        var shortTerm = new Draft(prize, prize, draft.expires().minusDays(1), draft.languages());
        assertThatThrownBy(() -> service.reviewReplacement(5, first, shortTerm)).hasMessage("INVALID");
        var review = service.reviewReplacement(5, first, draft);
        assertThat(review.preview().lines()).containsExactly(original.line());
        assertThat(review.images()).hasSize(1);
        var command = new Confirmation(draft, review.version(), UUID.randomUUID(), true);
        service.replace(5,7,first,command);
        var result = org.mockito.ArgumentCaptor.forClass(Document.class);
        verify(store).insert(result.capture(), any(), any());
        assertThat(result.getValue().replaces()).isEqualTo(first);
        assertThat(result.getValue().code()).isNotIn(first,second);
        verify(store, never()).record(eq(second),anyLong(),any());
        when(store.list(5)).thenReturn(List.of(active, revoked, new Entry(result.getValue(),false,false,1)));
        service.replace(5,7,first,command);
        assertThatThrownBy(() -> service.reviewReplacement(5,first,draft)).hasMessage("STALE");
        verify(store).insert(any(), any(), any());
    }
}
