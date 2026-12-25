package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.padelcoreservice.config.PlayerTelegramEarlyPriceProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlayerTelegramTariffsTest {
    private static final Instant START = Instant.parse("2030-12-20T16:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2030-12-18T16:00:00Z");
    private static final Locale RU = Locale.forLanguageTag("ru");
    private final Event event = mock(Event.class);
    private PlayerTelegramMessages messages;
    private PlayerTelegramTariffs tariffs;

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        messages = new PlayerTelegramMessages(source);
        tariffs = formatter(new PlayerTelegramEarlyPriceProperties(true, true, 42L));
        when(event.timeZone()).thenReturn("America/Argentina/Buenos_Aires");
    }

    @ParameterizedTest
    @CsvSource({"ru,РАННЕЕ БРОНИРОВАНИЕ,До,После", "es,RESERVA ANTICIPADA,Hasta,Después",
            "en,EARLY BOOKING,Until,After"})
    void offerAndSelectedReviewUseProfileLanguageAndEventTime(String language, String header, String until, String after) {
        var locale = Locale.forLanguageTag(language);
        var three = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer("10"));
        var five = choice(CanchaBookingPricing.FIVE_HOURS, DEADLINE, offer("10"));
        assertThat(tariffs.offerSummary(event, 42, List.of(three, five), locale))
                .contains(header, until, after, "2030", "13:00", "UTC-03:00", "27000 ARS", "30000 ARS", "36000 ARS", "40000 ARS")
                .doesNotContain("16:00");
        assertThat(tariffs.reviewSummary(event, 42, five, false, locale))
                .contains(header, until, after, "36000 ARS", "40000 ARS").doesNotContain("27000 ARS");
    }

    @ParameterizedTest
    @CsvSource({"ru,РАННЕЕ БРОНИРОВАНИЕ,До", "es,RESERVA ANTICIPADA,Hasta", "en,EARLY BOOKING,Until"})
    void onlyTheOfferTitleAndDeadlineAreBoldInUtf16(String language, String title, String until) {
        var locale = Locale.forLanguageTag(language);
        var choice = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer("10"));
        String summary = tariffs.offerSummary(event, 42, List.of(choice), locale);
        String prefix = "🎾 👩🏽‍🤝‍👨🏻 <b>Club</b> & *name*\n" + summary + "\n";
        String text = prefix + summary;
        var entities = tariffs.offerEntities(text, event, 42, List.of(choice), locale);
        assertThat(entities).hasSize(2).allSatisfy(entity -> {
            assertThat(entity.type()).isEqualTo("bold");
            assertThat(entity.offset()).isGreaterThanOrEqualTo(prefix.length());
            assertThat(entity.length()).isPositive();
        });
        var boldLines = entities.stream().map(entity -> text.substring(entity.offset(), entity.offset() + entity.length())).toList();
        assertThat(boldLines.get(0)).startsWith("🔥 ").contains(title).doesNotContain("\n");
        assertThat(boldLines.get(1)).startsWith("⏳ ").contains(until, "13:00").doesNotContain("\n");
        assertThat(text).contains(boldLines.get(0) + "\n\n" + boldLines.get(1), "<b>Club</b> & *name*");
        assertThat(tariffs.offerEntities(text, event, 7, List.of(choice), locale)).isEmpty();
        assertThat(tariffs.offerEntities("No offer", event, 42, List.of(choice), locale)).isEmpty();
        var expired = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE.plusNanos(1), offer("10"));
        assertThat(tariffs.offerEntities(text, event, 42, List.of(expired), locale)).isEmpty();
        String review = prefix + tariffs.reviewSummary(event, 42, choice, false, locale);
        assertThat(tariffs.offerEntities(review, event, 42, List.of(choice), locale))
                .hasSize(2).allSatisfy(entity -> assertThat(entity.offset()).isGreaterThanOrEqualTo(prefix.length()));
    }

    @Test void offerDisappearsStrictlyAfterInclusiveDeadline() {
        var boundary = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer("10"));
        var expired = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE.plusNanos(1), offer("10"));
        assertThat(tariffs.offerSummary(event, 42, List.of(boundary), RU)).contains("РАННЕЕ БРОНИРОВАНИЕ");
        assertThat(tariffs.offerSummary(event, 42, List.of(expired), RU)).isEmpty();
        assertThat(tariffs.reviewSummary(event, 42, expired, false, RU))
                .contains("Стоимость: 30000 ARS").doesNotContain("РАННЕЕ", "После", "До ", "27000");
    }

    @Test void zeroSavingAndAnotherChannelDoNotAdvertiseAnOffer() {
        var zero = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer("0"));
        var web = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE,
                new Offer(true, new BigDecimal("10"), null, DEADLINE, Set.of(Channel.WEB),
                        Set.of(CanchaBookingPricing.THREE_HOURS)));
        for (var choice : List.of(zero, web)) {
            assertThat(tariffs.offerSummary(event, 42, List.of(choice), RU)).isEmpty();
            assertThat(tariffs.reviewSummary(event, 42, choice, false, RU))
                    .contains("30000 ARS").doesNotContain("РАННЕЕ", "После", "Применена");
        }
    }

    @Test void onlyTheEligibleTariffHasAFuturePrice() {
        var offer = new Offer(true, new BigDecimal("10"), null, DEADLINE, Set.of(Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS));
        var three = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer);
        var five = choice(CanchaBookingPricing.FIVE_HOURS, DEADLINE, offer);
        assertThat(tariffs.offerSummary(event, 42, List.of(three, five), RU))
                .contains("3 часа — 27000 ARS", "После 18 декабря 2030, 13:00 — 30000 ARS.", "5 часов — 40000 ARS")
                .doesNotContain("13:00 — 40000 ARS");
        assertThat(tariffs.reviewSummary(event, 42, five, true, RU))
                .contains("Предварительная стоимость: 40000 ARS").doesNotContain("РАННЕЕ", "После");
    }

    @Test void relativeDeadlineAndAnExplicitZoneIgnoreTheMachineZone() {
        var relative = new Offer(true, new BigDecimal("10"), 48, null, Set.of(Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS));
        var choice = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, relative);
        when(event.timeZone()).thenReturn("Europe/Madrid");
        assertThat(tariffs.offerSummary(event, 42, List.of(choice), RU))
                .contains("18 декабря 2030, 17:00", "Время мероприятия", "UTC+01:00");
        when(event.timeZone()).thenReturn(null);
        assertThat(tariffs.offerSummary(event, 42, List.of(choice), RU))
                .contains("13:00", "Время Буэнос-Айреса");
    }

    @Test void pilotIsClosedByDefaultAndDoesNotChangeOtherPlayers() {
        var defaults = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("telegram.players.booking.early-price", PlayerTelegramEarlyPriceProperties.class);
        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.pilotEnabled()).isTrue();
        assertThat(defaults.allows(42)).isFalse();
        assertThat(new PlayerTelegramEarlyPriceProperties(true, true, null).allows(42)).isFalse();
        assertThat(new PlayerTelegramEarlyPriceProperties(true, true, 42L).allows(7)).isFalse();
        assertThat(new PlayerTelegramEarlyPriceProperties(true, false, null).allows(7)).isTrue();
        assertThat(new PlayerTelegramEarlyPriceProperties(true, false, null).allows(0)).isFalse();
        var choice = choice(CanchaBookingPricing.THREE_HOURS, DEADLINE, offer("10"));
        assertThat(tariffs.offerSummary(event, 7, List.of(choice), RU)).isEmpty();
        assertThat(tariffs.reviewSummary(event, 7, choice, false, RU))
                .contains("Применена ранняя цена").doesNotContain("РАННЕЕ БРОНИРОВАНИЕ");
        assertThat(formatter(defaults).offerSummary(event, 42, List.of(choice), RU)).isEmpty();
    }

    private PlayerTelegramTariffs formatter(PlayerTelegramEarlyPriceProperties properties) {
        return new PlayerTelegramTariffs(mock(CanchaBookingStore.class),
                new PlayerTelegramTariffProperties(true, false, null, Set.of()), messages, properties);
    }

    private Offer offer(String percentage) {
        return new Offer(true, new BigDecimal(percentage), null, DEADLINE, Set.of(Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS));
    }

    private PlayerTelegramTariffs.Choice choice(String code, Instant at, Offer offer) {
        var configuration = new CanchaBookingPricing.Configuration(1, CanchaBookingPricing.standardTariffs(), offer);
        var price = CanchaBookingPricing.calculate(configuration, code, Channel.TELEGRAM, START, at, true);
        return new PlayerTelegramTariffs.Choice(code.equals(CanchaBookingPricing.THREE_HOURS) ? "3" : "5",
                new Quote(10, Channel.TELEGRAM, price, at));
    }
}
