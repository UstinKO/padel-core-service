package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.PlayerEventOverview.Entry;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.config.PlayerTelegramEventPaymentProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramPaymentProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerTelegramEventPayments {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm 'UTC'xxx");
    private final PlayerTelegramEventPaymentProperties properties;
    private final PlayerTelegramPaymentProperties recipients;
    private final TournamentCardStore events;
    private final CanchaBookingStore prices;
    private final Payments payments;
    private final ReceiptStorage receipts;
    private final PlayerTelegramPaymentInstructions instructions;
    private final PlayerTelegramTariffs tariffs;
    private final PlayerTelegramMessages messages;

    public record View(String text, boolean upload) { }

    public Optional<View> view(Entry entry, long playerId, Locale locale) {
        if (!properties.allows(playerId) || entry.event().type() != TournamentType.CANCHA_ABIERTA
                || entry.event().modality() != Modalidad.INDIVIDUAL
                || entry.event().status() == TournamentStatus.CANCELADO
                || entry.event().status() == TournamentStatus.BORRADOR) {
            return Optional.empty();
        }
        return events.find(entry.event().id()).filter(event -> Boolean.TRUE.equals(event.isActive()))
                .filter(event -> recipients.allows(event.ownerId(), playerId))
                .flatMap(event -> prices.cycle(entry.registrationId(), entry.version()))
                .filter(cycle -> current(cycle, entry, playerId))
                .map(cycle -> describe(entry, cycle, locale));
    }

    private boolean current(Cycle cycle, Entry entry, long playerId) {
        boolean tariff = CanchaBookingPricing.THREE_HOURS.equals(cycle.price().tariffCode())
                || CanchaBookingPricing.FIVE_HOURS.equals(cycle.price().tariffCode());
        boolean placed = cycle.status() == RegistrationStatus.WAITLIST
                || cycle.status() == RegistrationStatus.CONFIRMED && cycle.fixedAt() != null;
        return cycle.registrationId() == entry.registrationId() && cycle.version() == entry.version()
                && cycle.eventId() == entry.event().id() && cycle.playerId() == playerId
                && cycle.status() == entry.registrationStatus() && cycle.cancelledAt() == null
                && placed && tariff && "ARS".equals(cycle.price().currency())
                && cycle.price().finalAmount().signum() > 0;
    }

    private View describe(Entry entry, Cycle cycle, Locale locale) {
        boolean reserve = cycle.status() == RegistrationStatus.WAITLIST;
        String title = messages.text("menu.payment.button", locale) + "\n\n"
                + messages.eventName(entry.event().name(), locale) + "\n" + entry.event().startsAt().format(DATE)
                + "\n\n" + messages.text(reserve ? "booking.tariff.preliminary" : "booking.tariff.fixed", locale,
                        tariffs.label(cycle.price(), locale), tariffs.amount(cycle.price()));
        if (reserve) {
            return new View(title + "\n\n" + messages.text("menu.payment.reserve", locale), false);
        }
        var active = payments.forRegistration(cycle.registrationId()).stream()
                .filter(row -> Boolean.TRUE.equals(row.active())).map(row -> row.details().status()).toList();
        if (active.contains(PaymentStatus.PAID)) {
            return new View(title + "\n\n" + messages.text("menu.payment.paid", locale), false);
        }
        if (active.contains(PaymentStatus.PROCESSING) || pending(cycle)) {
            return new View(title + "\n\n" + messages.text("menu.payment.pending", locale), false);
        }
        return new View(title + "\n\n" + instructions.details(cycle.price(), locale), true);
    }

    private boolean pending(Cycle cycle) {
        return receipts.list(cycle.eventId()).stream().filter(row -> row.currentCycle())
                .filter(row -> row.registrationId() == cycle.registrationId() && row.registrationVersion() == cycle.version())
                .filter(row -> row.playerId() == cycle.playerId()).anyMatch(row -> row.state() == State.PENDING);
    }
}
