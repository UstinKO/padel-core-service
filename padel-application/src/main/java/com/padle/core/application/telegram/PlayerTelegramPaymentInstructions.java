package com.padle.core.application.telegram;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.TelegramBooking.Outcome;
import com.padle.core.application.telegram.TelegramBooking.PricedResult;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerTelegramPaymentInstructions {
    public interface Settings {
        boolean allows(Long ownerId, long playerId);
        String bankAlias();
        String bybitUid();
        Optional<BigDecimal> usdt(Price price);
    }

    private final Settings properties;
    private final CanchaBookingStore prices;
    private final Payments payments;
    private final TelegramText messages;

    public Optional<String> afterBooking(PricedResult result, long playerId, Locale locale) {
        var booking = result.result();
        if (booking.outcome() != Outcome.CREATED || booking.status() != RegistrationStatus.CONFIRMED
                || !TelegramBooking.Category.CANCHA.matches(booking.event())
                || !properties.allows(booking.event().ownerId(), playerId)) return Optional.empty();
        return prices.cycle(result.registrationId(), result.version())
                .filter(cycle -> current(cycle, result, playerId))
                .filter(cycle -> !alreadyPaying(cycle.registrationId()))
                .map(cycle -> details(cycle.price(), locale));
    }

    private boolean current(Cycle cycle, PricedResult result, long playerId) {
        return cycle.registrationId() == result.registrationId() && cycle.version() == result.version()
                && cycle.eventId() == result.result().event().id() && cycle.playerId() == playerId
                && cycle.status() == RegistrationStatus.CONFIRMED && cycle.channel() == Channel.TELEGRAM
                && cycle.fixedAt() != null && cycle.cancelledAt() == null
                && "ARS".equals(cycle.price().currency()) && cycle.price().finalAmount().signum() > 0;
    }

    private boolean alreadyPaying(long registrationId) {
        return payments.forRegistration(registrationId).stream().filter(row -> Boolean.TRUE.equals(row.active()))
                .anyMatch(row -> row.details().status() == PaymentStatus.PAID || row.details().status() == PaymentStatus.PROCESSING);
    }

    public String details(Price price, Locale locale) {
        String bank = messages.text("booking.payment.bank", locale, amount(price.finalAmount(), locale), properties.bankAlias());
        String bybit = properties.usdt(price).map(value -> "\n\n" + messages.text("booking.payment.bybit", locale,
                amount(value, locale), properties.bybitUid())).orElse("");
        return messages.text("booking.payment.heading", locale) + "\n\n" + bank + bybit
                + "\n\n" + messages.text("booking.payment.review", locale);
    }

    private String amount(BigDecimal value, Locale locale) {
        var format = NumberFormat.getNumberInstance(locale);
        format.setMaximumFractionDigits(Math.max(0, value.scale()));
        return format.format(value);
    }
}
