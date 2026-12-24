package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloStandings;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.messageresolver.StandardMessageResolver;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import static org.assertj.core.api.Assertions.assertThat;

class UnratedMixedHistoryTemplateTest {
    record Player(long id) { public long getId() { return id; } }
    @Test
    void existingEloCardIncludesMixedInSameListAndStillRendersWhenFlagOff() throws Exception {
        var props = new Properties();
        try (var stream = getClass().getResourceAsStream("/i18n/messages_ru.properties")) {
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html"); resolver.setCharacterEncoding("UTF-8");
        var messages = new StandardMessageResolver(); messages.setDefaultMessages(props);
        var engine = new SpringTemplateEngine(); engine.setTemplateResolver(resolver); engine.setMessageResolver(messages);
        var servlet = new MockServletContext();
        try (var application = new StaticWebApplicationContext()) {
            application.setServletContext(servlet); application.refresh();
            var exchange = JakartaServletWebApplication.buildApplication(servlet)
                    .buildExchange(new MockHttpServletRequest(servlet), new MockHttpServletResponse());
            var context = new WebContext(exchange, Locale.forLanguageTag("ru"));
            context.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                    new ThymeleafEvaluationContext(application, new DefaultConversionService()));
            var day = LocalDate.of(2026, 11, 28);
            var event = new EloStandings.TournamentElo(day, "C8", 1500, 4, 1, 1, "Americano", "americano", null);
            var row = new EloStandings.Row(7L, "Player", "C8", true, BigDecimal.valueOf(1500),
                    1, 1, 1, null, List.of(), new EloStandings.Achievements(1, 1, 0, 0), List.of(event));
            context.setVariable("player", new Player(7)); context.setVariable("eloRow", row);
            context.setVariable("previewElo", new EloStandings.Snapshot(day, List.of(row)));
            var withoutMixed = engine.process("fragments/elo-preview", Set.of("playerCard"), context);
            assertThat(withoutMixed).contains("Americano", "data-stat=\"tournaments\">1</dd>")
                    .doesNotContain("data-unrated=\"true\"");
            context.setVariable("unratedMixedByPlayer", Map.of(7L, List.of(new PilotEloRefresh.UnratedTournament(
                    day, "Mixto SUMA 15", "SUMA_15", "/tournaments/team-playoff/196"))));
            var withMixed = engine.process("fragments/elo-preview", Set.of("playerCard"), context);
            assertThat(withMixed).contains("Americano", "Mixto SUMA 15", "data-unrated=\"true\"", "Парный микст",
                    "data-stat=\"tournaments\">2</dd>");
        }
    }
    @ParameterizedTest
    @CsvSource({"ru,Турниры", "es,Torneos", "en,Tournaments"})
    void mixedOnlyPlayerSeesHistoryWithoutEloCard(String language, String heading) throws Exception {
        var properties = new Properties();
        try (var stream = getClass().getResourceAsStream("/i18n/messages_" + language + ".properties")) {
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html"); resolver.setCharacterEncoding("UTF-8");
        var messages = new StandardMessageResolver(); messages.setDefaultMessages(properties);
        var engine = new SpringTemplateEngine(); engine.setTemplateResolver(resolver); engine.setMessageResolver(messages);
        var servlet = new MockServletContext();
        try (var application = new StaticWebApplicationContext()) {
            application.setServletContext(servlet); application.refresh();
            var exchange = JakartaServletWebApplication.buildApplication(servlet)
                    .buildExchange(new MockHttpServletRequest(servlet), new MockHttpServletResponse());
            var context = new WebContext(exchange, Locale.forLanguageTag(language));
            context.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                    new ThymeleafEvaluationContext(application, new DefaultConversionService()));
            context.setVariable("player", new Player(7));
            context.setVariable("unratedMixedByPlayer", Map.of(7L, List.of(new PilotEloRefresh.UnratedTournament(
                    LocalDate.of(2026, 11, 28), "Mixto SUMA 15", "SUMA_15", "/tournaments/team-playoff/196"))));
            var html = engine.process("fragments/elo-unrated-mixed", Set.of("history"), context);
            assertThat(html).contains(heading, "Mixto SUMA 15", "28/11/2026", "/tournaments/team-playoff/196");
            assertThat(html).doesNotContain("??elo.mixed", "+0 Elo");
            Files.createDirectories(Path.of("target/mixed-history-preview"));
            Files.writeString(Path.of("target/mixed-history-preview/" + language + ".html"), html);
        }
    }
}
