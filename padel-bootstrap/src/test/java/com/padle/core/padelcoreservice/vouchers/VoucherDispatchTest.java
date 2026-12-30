package com.padle.core.padelcoreservice.vouchers;

import com.padle.core.application.vouchers.VoucherChannels;
import com.padle.core.application.vouchers.VoucherDispatch;
import com.padle.core.application.vouchers.VoucherLog;
import com.padle.core.application.vouchers.VoucherService;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.notification.EmailDelivery;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static com.padle.core.application.vouchers.VoucherLog.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VoucherDispatchTest {
    private final PlayerProfiles players = mock(PlayerProfiles.class);
    private final PlayerTelegramConnections links = mock(PlayerTelegramConnections.class);
    private final PlayerTelegramDelivery.Access access = mock(PlayerTelegramDelivery.Access.class);
    private final PlayerTelegramDelivery telegram = mock(PlayerTelegramDelivery.class);
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final EmailDelivery mail = mock(EmailDelivery.class);
    private final VoucherService service = mock(VoucherService.class);
    private final UUID code = UUID.randomUUID();
    private final OffsetDateTime now = OffsetDateTime.parse("2027-03-10T14:00Z");
    private final List<Attempt> history = new ArrayList<>();
    private boolean consent = true;
    private final byte[] png = {42};
    private final VoucherLog journal = new VoucherLog() {
        public boolean permitted(long id, String email) { return consent && id == 4 && email.equals("a@example.test"); }
        public List<Due> due(OffsetDateTime time) { return List.of(new Due(2, code)); }
        public List<Attempt> list(long event) { return List.copyOf(history); }
        public void start(UUID id, Purpose purpose, Channel channel, UUID request, Long actor) {
            history.add(0, new Attempt(id, purpose, channel, State.UNKNOWN, request, actor, now, null));
        }
        public void finish(UUID request, State state, Long message, OffsetDateTime retry) {
            var row = history.get(0);
            assertThat(row.request()).isEqualTo(request);
            history.set(0, new Attempt(code, row.purpose(), row.channel(), state, request, row.actor(), now, retry));
        }
    };

    private VoucherDispatch dispatcher(OffsetDateTime time) {
        var channels = new VoucherChannels(players, links, access, telegram, api, mail,
                new VoucherChannels.Settings(true, true, true), journal, doc -> "notice");
        return new VoucherDispatch(service, channels, journal, new VoucherDispatch.Boundary() {
            public <T> T isolated(Supplier<T> work) { return work.get(); }
        }, Clock.fixed(time.toInstant(), ZoneOffset.UTC));
    }

    @BeforeEach
    void setup() {
        var person = new PlayerProfiles.Profile(4L, "Luz", "A", "a@example.test", "+54 9 11 0000 0000",
                null, null, "es", false, null, true, true, null, null, null);
        when(players.findById(4L)).thenReturn(Optional.of(person));
        when(access.allowsPlayer(4L)).thenReturn(true);
        when(access.allowsEvent(2L)).thenReturn(true);
        when(api.available()).thenReturn(true);
        when(links.connection(4L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(4, 18, 18, true)));
        var winner = new Winner("p4", 4L, 1, "Luz", "es");
        var podium = new Podium(2, "Open", "C7", "Club", LocalDate.of(2027,1,10), "UTC", 1, List.of(winner));
        var line = new Line(winner, BigDecimal.TEN, "es", false);
        var preview = new Preview(podium, null, podium.date(), podium.date().plusMonths(3), List.of(line), line.amount());
        var doc = new Document(code, UUID.randomUUID(), preview, line, "terms", "v1");
        var entry = new Entry(doc, false, false, 1);
        when(service.deliverable(2, code)).thenReturn(entry);
        when(service.today(podium)).thenReturn(now.toLocalDate());
        when(service.register(2)).thenReturn(new VoucherService.Register(List.of(entry), List.of()));
        when(service.png(2, code)).thenReturn(png);
    }

    private VoucherDispatch.Command command(int attempts) {
        return new VoucherDispatch.Command(UUID.randomUUID(), 1, attempts, "¡Bravo!", true);
    }

    @Test
    void personalFileUsesOriginalOnlyOnceAndConfirmationIsRequired() {
        var dispatch = dispatcher(now);
        var request = command(0);
        assertThatThrownBy(() -> dispatch.send(2, 8, code, new VoucherDispatch.Command(request.request(),1,0,"test",false)))
                .hasMessage("INVALID");
        when(telegram.sendPersonal(2, 4, 18, "¡Bravo!", png)).thenReturn(new PlayerTelegramApi.Result("SENT", 17L));
        dispatch.send(2, 8, code, request);
        dispatcher(now).send(2, 8, code, request);
        assertThatThrownBy(() -> dispatch.send(2, 9, code, command(1))).hasMessage("ISSUED");
        assertThat(history).hasSize(1);
        assertThat(history.get(0).state()).isEqualTo(State.SENT);
        verify(telegram).sendPersonal(2, 4, 18, "¡Bravo!", png);
        verifyNoInteractions(mail);
    }

    @Test
    void failedDeliveryCanOnlyBeRetriedWithFreshConfirmation() {
        when(telegram.sendPersonal(2,4,18,"¡Bravo!",png)).thenReturn(new PlayerTelegramApi.Result("FAILED",null),
                new PlayerTelegramApi.Result("SENT",4L));
        var dispatch = dispatcher(now);
        dispatch.send(2,8,code,command(0));
        assertThatThrownBy(() -> dispatch.send(2,9,code,command(0))).hasMessage("STALE");
        dispatch.send(2,8,code,command(1));
        assertThat(history).extracting(Attempt::state).containsExactly(State.SENT, State.FAILED);
    }

    @Test
    void manualChatOnlyPreparesAndDoesNotDeliver() {
        var request = command(0);
        assertThat(dispatcher(now).whatsapp(2,8,code,request).phone()).isEqualTo("5491100000000");
        dispatcher(now).whatsapp(2,8,code,request);
        assertThat(history).extracting(Attempt::state).containsExactly(State.PREPARED);
        verifyNoInteractions(telegram, mail);
    }

    @Test
    void uncertainTelegramResultBlocksEvenAnAlreadyOpenManualChatForm() {
        when(telegram.sendPersonal(2, 4, 18, "¡Bravo!", png)).thenThrow(new IllegalStateException("timeout"));
        var dispatch = dispatcher(now);
        dispatch.send(2, 8, code, command(0));
        assertThatThrownBy(() -> dispatch.whatsapp(2, 8, code, command(0))).hasMessage("STALE");
        assertThatThrownBy(() -> dispatch.whatsapp(2, 8, code, command(1))).hasMessage("ISSUED");
        assertThat(history).extracting(Attempt::state).containsExactly(State.UNKNOWN);
    }

    @Test
    void unknownDeliveryIsNeverRepeatedAcrossRestarts() {
        when(telegram.sendPersonal(2,4,18,"notice",null)).thenThrow(new IllegalStateException("timeout"));
        dispatcher(now).scheduled();
        dispatcher(now.plusDays(1)).scheduled();
        assertThat(history).extracting(Attempt::state).containsExactly(State.UNKNOWN);
        verifyNoInteractions(mail);
    }

    @Test
    void retriesOnceThenFallsBackWithConsent() {
        when(telegram.sendPersonal(2,4,18,"notice",null)).thenReturn(new PlayerTelegramApi.Result("FAILED",null));
        for (int minutes : new int[] {0, 3, 30, 35, 40}) dispatcher(now.plusMinutes(minutes)).scheduled();
        assertThat(history).extracting(Attempt::state).containsExactly(State.SENT, State.FALLBACK, State.FAILED);
        verify(telegram, times(2)).sendPersonal(2,4,18,"notice",null);
        verify(mail).sendText("a@example.test", "1-Padel · Sixty/HWS", "notice");
    }

    @Test
    void noGroupNoUnconsentedEmail() {
        when(links.connection(4L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(4,18,-10,true)));
        consent = false;
        dispatcher(now).scheduled();
        assertThat(history).extracting(Attempt::state).containsExactly(State.UNDELIVERABLE);
        verifyNoInteractions(telegram, mail);
    }

    @Test
    void consentRecheckedAfterClaim() {
        when(links.preference(4)).thenReturn(PlayerTelegramConnections.Preference.WHATSAPP);
        when(players.isMerged(4)).thenReturn(false,true);
        dispatcher(now).scheduled();
        assertThat(history).extracting(Attempt::state).containsExactly(State.UNDELIVERABLE);
        verifyNoInteractions(telegram, mail);
    }

    @Test
    void revokedOrUsedAfterReservationPreventsSend() {
        var entry = service.deliverable(2,code);
        when(service.deliverable(2,code)).thenReturn(entry).thenThrow(new Rejected(Failure.STALE));
        dispatcher(now).scheduled();
        assertThat(history).extracting(Attempt::state).containsExactly(State.SKIPPED);
        verifyNoInteractions(telegram, mail);
    }
}
