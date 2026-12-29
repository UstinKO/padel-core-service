package com.padle.core.padelcoreservice.controller.admin;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.messageresolver.StandardMessageResolver;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class PrizeVoucherTemplateTest {
    @ParameterizedTest
    @CsvSource({"ru,Призы и ваучеры", "es,Premios y vouchers", "en,Prizes and vouchers"})
    void localizedPanelKeepsContextAndUsesExplicitConfirmation(String language, String title) throws IOException {
        var properties = new Properties();
        try (var stream = getClass().getResourceAsStream("/i18n/messages_" + language + ".properties")) {
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        var messages = new StandardMessageResolver();
        messages.setDefaultMessages(properties);
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setMessageResolver(messages);
        var servlet = new MockServletContext();
        var request = new MockHttpServletRequest(servlet);
        request.setContextPath("/padel");
        var exchange = JakartaServletWebApplication.buildApplication(servlet)
                .buildExchange(request, new MockHttpServletResponse());
        var html = engine.process("fragments/prize-vouchers",
                new WebContext(exchange, Locale.forLanguageTag(language), Map.of("id", 77L)));
        assertThat(html).contains(title, "data-url=\"/padel/admin/tournaments/77/vouchers\"",
                "data-key=\"confirm\"", "data-key=\"STALE\"", "%amount%", "%name%")
                .doesNotContain("??prize.", "250000", "150000");
    }
}
