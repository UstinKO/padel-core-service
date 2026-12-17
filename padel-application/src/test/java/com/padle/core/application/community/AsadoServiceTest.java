package com.padle.core.application.community;

import com.padle.core.application.community.AsadoModels.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AsadoServiceTest {
    private final MemoryStore store = new MemoryStore();
    private final AsadoService service = new AsadoService(store, new Settings(226, new BigDecimal("20000"), true));

    @Test
    void telegramIsMandatoryAndTelephoneDoesNotReplaceIt() {
        for (var invalid : List.of("", "+5491123456789", "123456789", "https://t.me/share/url", "@abc?start=test",
                "https://example.com/username", "username/extra", "@")) {
            assertThatThrownBy(() -> service.save(10, input(invalid, 1, 0)))
                    .isInstanceOf(AsadoException.class).hasMessage("TELEGRAM_REQUIRED");
        }
        assertThatThrownBy(() -> service.save(10, input(null, 1, 0))).hasMessage("TELEGRAM_REQUIRED");
        assertThat(store.signups).isEmpty();
    }

    @Test
    void normalizesHandleAndTelegramLinksWithoutAllowingOtherDestinations() {
        for (var value : List.of("@Player_123", "Player_123", "t.me/Player_123", " https://t.me/Player_123 ")) {
            assertThat(AsadoService.normalizeTelegram(value)).isEqualTo("@player_123");
        }
        assertThat(service.save(10, input("@Player_123", 1, 0)).telegramUrl()).isEqualTo("https://t.me/player_123");
    }

    @Test
    void oneAccountIncludesGuestsAndRepeatedSubmissionDoesNotDuplicateSignupOrHistory() {
        var first = service.save(10, input("@player_123", 3, 0));
        assertThat(first.total()).isEqualByComparingTo("60000");
        assertThat(first.amountPaid()).isZero();
        assertThat(service.save(10, input("@player_123", 3, 0))).isEqualTo(first);
        assertThat(store.changes).containsExactly(Action.REGISTER);
        assertThat(store.signups).hasSize(1);
    }

    @Test
    void staleDifferentUpdateIsRejectedAndCannotOverwriteNewerPayment() {
        service.save(10, input("@player_123", 1, 0));
        service.payment(10, new BigDecimal("20000"), 1, 50);
        assertThatThrownBy(() -> service.save(10, input("@player_123", 2, 1))).hasMessage("VERSION_CONFLICT");
        assertThat(service.overview(10).signup().orElseThrow().amountPaid()).isEqualByComparingTo("20000");
    }

    @Test
    void editingAndCancellingPreserveMoneyAndExposeOverpaymentInsteadOfErasingIt() {
        service.save(10, input("@player_123", 2, 0));
        service.payment(10, new BigDecimal("40000"), 1, 50);
        var edited = service.save(10, input("@player_123", 1, 2));
        assertThat(edited.overpaid()).isEqualByComparingTo("20000");
        var cancelled = service.cancel(10, 3);
        assertThat(cancelled.amountPaid()).isEqualByComparingTo("40000");
        assertThat(cancelled.total()).isZero();
        assertThat(service.register().totals().people()).isZero();
        assertThat(service.register().totals().overpaid()).isEqualByComparingTo("40000");
        assertThat(service.overview(11).signup()).isEmpty();
        assertThat(store.changes).containsExactly(Action.REGISTER, Action.PAYMENT, Action.UPDATE, Action.CANCEL);
    }

    @Test
    void invalidInputsAndClosedRegistrationDoNotSaveAnything() {
        assertThatThrownBy(() -> service.save(10, input("@player_123", 0, 0))).hasMessage("PEOPLE_REQUIRED");
        assertThatThrownBy(() -> service.save(10, new Input("@player_123", 1, null, 0)))
                .hasMessage("PAYMENT_METHOD_REQUIRED");
        var closed = new AsadoService(store, new Settings(226, BigDecimal.TEN, false));
        assertThatThrownBy(() -> closed.save(10, input("@player_123", 1, 0))).hasMessage("REGISTRATION_CLOSED");
        assertThatThrownBy(() -> service.payment(10, new BigDecimal("-1"), 1, 50)).hasMessage("INVALID_PAYMENT");
        assertThat(store.signups).isEmpty();
    }

    @Test
    void closedRegistrationStillAllowsCancellingAndPaymentsAreNeverInferredFromMethod() {
        service.save(10, input("@player_123", 1, 0));
        var closed = new AsadoService(store, new Settings(226, BigDecimal.TEN, false));
        assertThat(closed.cancel(10, 1).active()).isFalse();
        assertThat(service.register().totals().received()).isZero();
    }

    @Test
    void mixedPortionsArePricedOnServerAndRepeatedSubmissionKeepsVersion() {
        var input = new Input("@player_123", null, PaymentMethod.TRANSFER, 0, 2, 1);
        var signup = service.save(10, input);
        assertThat(signup.people()).isEqualTo(3);
        assertThat(signup.smallPortions()).isEqualTo(2);
        assertThat(signup.standardPortions()).isEqualTo(1);
        assertThat(signup.meatGrams()).isEqualTo(1000);
        assertThat(signup.total()).isEqualByComparingTo("73000");
        assertThat(service.save(10, input).version()).isEqualTo(1);
        assertThat(store.changes).containsExactly(Action.REGISTER);
        var totals = service.register().totals();
        assertThat(totals.smallPortions()).isEqualTo(2);
        assertThat(totals.standardPortions()).isEqualTo(1);
        assertThat(totals.meatGrams()).isEqualTo(1000);
    }

    @Test
    void changingPortionSizeKeepsPaymentsAndCancellationKeepsComposition() {
        service.save(10, new Input("@player_123", null, PaymentMethod.ON_SITE, 0, 0, 1));
        service.payment(10, new BigDecimal("33000"), 1, 50);
        var changed = service.save(10, new Input("@player_123", null, PaymentMethod.ON_SITE, 2, 1, 0));
        assertThat(changed.total()).isEqualByComparingTo("20000");
        assertThat(changed.amountPaid()).isEqualByComparingTo("33000");
        assertThat(changed.overpaid()).isEqualByComparingTo("13000");
        var cancelled = service.cancel(10, 3);
        assertThat(cancelled.smallPortions()).isEqualTo(1);
        assertThat(cancelled.standardPortions()).isZero();
        assertThat(service.register().totals().smallPortions()).isZero();
        assertThat(service.register().totals().received()).isEqualByComparingTo("33000");
    }

    @Test
    void standardAndSmallOrdersOfSameCountAreDifferentAndPricesSurvivePayment() {
        var first = service.save(10, input("@player_123", 1, 0));
        assertThat(first.smallPortions()).isEqualTo(1);
        var standard = service.save(10, new Input("@player_123", null, PaymentMethod.TRANSFER, 1, 0, 1));
        assertThat(standard.version()).isEqualTo(2);
        assertThat(standard.total()).isEqualByComparingTo("33000");
        var paid = service.payment(10, new BigDecimal("10000"), 2, 50);
        assertThat(paid.standardPortions()).isEqualTo(1);
        assertThat(paid.total()).isEqualByComparingTo("33000");
        assertThat(paid.outstanding()).isEqualByComparingTo("23000");
    }

    @Test
    void invalidMixedOrdersCannotOverflowCountsOrStoredMoney() {
        for (var input : List.of(
                new Input("@player_123", null, PaymentMethod.TRANSFER, 0, 0, 0),
                new Input("@player_123", null, PaymentMethod.TRANSFER, 0, -1, 2),
                new Input("@player_123", null, PaymentMethod.TRANSFER, 0, 1, -1),
                new Input("@player_123", 3, PaymentMethod.TRANSFER, 0, 1, 1),
                new Input("@player_123", null, PaymentMethod.TRANSFER, 0, Integer.MAX_VALUE, 1),
                new Input("@player_123", null, PaymentMethod.TRANSFER, 0, 0, Integer.MAX_VALUE))) {
            assertThatThrownBy(() -> service.save(10, input)).hasMessage("PEOPLE_REQUIRED");
        }
        assertThat(store.signups).isEmpty();
    }

    private Input input(String telegram, int people, long version) {
        return new Input(telegram, people, PaymentMethod.TRANSFER, version);
    }

    private static final class MemoryStore implements AsadoStore {
        final Map<Long, Signup> signups = new HashMap<>();
        final List<Action> changes = new ArrayList<>();
        @Override public void lockPlayer(long playerId) {}
        @Override public Optional<Signup> find(long tournamentId, long playerId) { return Optional.ofNullable(signups.get(playerId)); }
        @Override public List<Signup> list(long tournamentId) { return List.copyOf(signups.values()); }
        @Override public Signup save(Signup signup, Action action, long actorId, boolean organizer) {
            signups.put(signup.playerId(), signup); changes.add(action); return signup;
        }
    }
}
