package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramEarlyPriceProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Entity;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.text.NumberFormat;
import java.util.stream.Collectors;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerTelegramTariffs {
    private final CanchaBookingStore prices;
    private final PlayerTelegramTariffProperties properties;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramEarlyPriceProperties earlyPrice;

    public record Choice(String selector, Quote quote) { }

    public boolean configured(Event event, long playerId) {
        return PlayerTelegramBookingService.Category.CANCHA.matches(event) && prices.configuration(event.id(), playerId, Channel.TELEGRAM).isPresent();
    }

    public List<Choice> choices(Event event, long playerId, long issued) {
        if (!properties.allows(playerId) || !PlayerTelegramBookingService.Category.CANCHA.matches(event)) {
            return List.of();
        }
        var at = Instant.ofEpochSecond(issued);
        var starts = EventSchedule.start(event.fechaInicio(), event.horaInicio(), event.timeZone()).toInstant();
        return prices.configuration(event.id(), playerId, Channel.TELEGRAM).stream().flatMap(configuration -> configuration.tariffs().stream()
                .filter(row -> row.active() && supported(row.code()))
                .map(row -> new Choice(selector(row.code()), new Quote(event.id(), Channel.TELEGRAM,
                        CanchaBookingPricing.calculate(configuration, row.code(), Channel.TELEGRAM, starts, at, true), at))))
                .toList();
    }

    public Choice choice(Event event, long playerId, String selector, long issued) {
        return choices(event, playerId, issued).stream().filter(row -> row.selector().equals(selector))
                .findFirst().orElseThrow(() -> new AccountException(HttpStatus.CONFLICT, "TELEGRAM_BOOKING_UNAVAILABLE"));
    }

    public String label(Price price, Locale locale) {
        return messages.text("booking.tariff." + selector(price.tariffCode()), locale);
    }

    public String amount(Price price) {
        return price.finalAmount().stripTrailingZeros().toPlainString() + " " + price.currency();
    }

    public String offerSummary(Event event, long playerId, List<Choice> choices, Locale locale) {
        if (!earlyPrice.allows(playerId)) return "";
        return choices.stream().filter(choice -> hasOffer(choice.quote().price())).findFirst()
                .map(choice -> "\n\n" + offerHeader(event, choice.quote().price(), locale) + "\n\n"
                        + choices.stream().map(row -> choiceSummary(event, row.quote().price(), locale))
                        .collect(Collectors.joining("\n\n")))
                .orElse("");
    }

    public String reviewSummary(Event event, long playerId, Choice choice, boolean preliminary, Locale locale) {
        Price price = choice.quote().price();
        String key = preliminary ? "booking.tariff.preliminary" : "booking.tariff.quote";
        if (!earlyPrice.allows(playerId)) return summary(price, key, locale);
        return baseSummary(price, key, locale) + (hasOffer(price)
                ? "\n\n" + offerHeader(event, price, locale) + "\n" + afterPrice(event, price, locale) : "");
    }

    private String choiceSummary(Event event, Price price, Locale locale) {
        return messages.text("booking.tariff.early.choice", locale, label(price, locale), amount(price))
                + (hasOffer(price) ? "\n" + afterPrice(event, price, locale) : "");
    }

    public List<Entity> offerEntities(String text, Event event, long playerId, List<Choice> choices, Locale locale) {
        if (!earlyPrice.allows(playerId)) return List.of();
        return choices.stream().map(choice -> choice.quote().price()).filter(this::hasOffer).findFirst()
                .map(price -> {
                    String title = offerTitle(price, locale);
                    String until = offerUntil(event, price, locale);
                    int start = text.lastIndexOf(offerHeader(event, price, locale));
                    return start < 0 ? List.<Entity>of() : List.of(
                            new Entity("bold", start, title.length()),
                            new Entity("bold", start + title.length() + 2, until.length()));
                }).orElse(List.of());
    }

    private String offerHeader(Event event, Price price, Locale locale) {
        var deadline = price.offerDeadline().atZone(EventSchedule.zone(event.timeZone()));
        String zoneKey = EventSchedule.DEFAULT_ZONE.equals(deadline.getZone().getId())
                ? "booking.tariff.early.buenosAires" : "booking.tariff.early.eventZone";
        String offset = deadline.getOffset().getTotalSeconds() == 0 ? "UTC" : "UTC" + deadline.getOffset().getId();
        String zone = messages.text(zoneKey, locale, offset);
        return offerTitle(price, locale) + "\n\n" + offerUntil(event, price, locale) + "\n" + zone;
    }

    private String offerTitle(Price price, Locale locale) {
        return messages.text("booking.tariff.early.header", locale,
                NumberFormat.getNumberInstance(locale).format(price.discountPercentage()));
    }

    private String offerUntil(Event event, Price price, Locale locale) {
        return messages.text("booking.tariff.early.until", locale, deadline(event, price, locale));
    }

    private String afterPrice(Event event, Price price, Locale locale) {
        return messages.text("booking.tariff.early.after", locale, deadline(event, price, locale),
                price.standardAmount().stripTrailingZeros().toPlainString() + " " + price.currency());
    }

    private String deadline(Event event, Price price, Locale locale) {
        return DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", locale)
                .withZone(EventSchedule.zone(event.timeZone())).format(price.offerDeadline());
    }

    private boolean hasOffer(Price price) {
        return price.earlyBooking() && price.discountAmount().signum() > 0
                && price.finalAmount().compareTo(price.standardAmount()) < 0;
    }

    public String summary(Price price, boolean preliminary, Locale locale) {
        return summary(price, preliminary ? "booking.tariff.preliminary" : "booking.tariff.fixed", locale);
    }

    private String summary(Price price, String key, Locale locale) {
        String text = baseSummary(price, key, locale);
        if (price.earlyBooking()) {
            text += "\n" + messages.text("booking.tariff.discount", locale,
                    price.standardAmount().stripTrailingZeros().toPlainString() + " " + price.currency());
        }
        return text;
    }

    private String baseSummary(Price price, String key, Locale locale) {
        return messages.text(key, locale, label(price, locale), amount(price));
    }

    public Optional<String> saved(long registrationId, long version, long playerId, Locale locale) {
        return prices.cycle(registrationId, version).filter(cycle -> cycle.playerId() == playerId)
                .filter(cycle -> supported(cycle.price().tariffCode()))
                .map(cycle -> {
                    String key = cycle.fixedAt() == null && cycle.status() == RegistrationStatus.WAITLIST
                            ? "booking.tariff.preliminary" : "booking.tariff.fixed";
                    return earlyPrice.allows(playerId) ? baseSummary(cycle.price(), key, locale)
                            : summary(cycle.price(), key, locale);
                });
    }

    public String familyHint(Event event, List<Choice> choices, Locale locale) {
        return properties.familyHintFor(event.id()) && choices.stream().anyMatch(row -> row.selector().equals("5"))
                ? "\n\n" + messages.text("booking.tariff.family", locale) : "";
    }

    private static boolean supported(String code) {
        return CanchaBookingPricing.THREE_HOURS.equals(code) || CanchaBookingPricing.FIVE_HOURS.equals(code);
    }

    private static String selector(String code) {
        return switch (code) {
            case CanchaBookingPricing.THREE_HOURS -> "3";
            case CanchaBookingPricing.FIVE_HOURS -> "5";
            default -> throw new IllegalArgumentException("Неподдерживаемый тариф Telegram");
        };
    }
}
