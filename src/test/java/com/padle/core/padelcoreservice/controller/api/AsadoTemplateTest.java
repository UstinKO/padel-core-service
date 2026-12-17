package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Properties;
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

class AsadoTemplateTest {
    @ParameterizedTest
    @CsvSource({"ru,false,Твой Telegram", "es,false,Tu Telegram", "en,false,Your Telegram",
            "ru,true,Асадо — список участников", "es,true,Asado — participantes", "en,true,Asado — participants"})
    void rendersRealFormAndPrivateRegisterWithoutMissingTranslations(String language, boolean admin, String label) throws Exception {
        var messages = new Properties();
        try (var input = getClass().getResourceAsStream("/i18n/messages_" + language + ".properties")) {
            messages.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html"); resolver.setCharacterEncoding("UTF-8");
        var translations = new StandardMessageResolver(); translations.setDefaultMessages(messages);
        var engine = new SpringTemplateEngine(); engine.setTemplateResolver(resolver); engine.setMessageResolver(translations);
        var servlet = new MockServletContext();
        try (var application = new StaticWebApplicationContext()) {
            application.setServletContext(servlet); application.refresh();
            var exchange = JakartaServletWebApplication.buildApplication(servlet)
                    .buildExchange(new MockHttpServletRequest(servlet), new MockHttpServletResponse());
            var context = new WebContext(exchange, Locale.forLanguageTag(language));
            context.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                    new ThymeleafEvaluationContext(application, new DefaultConversionService()));
            context.setVariable("asadoAdmin", admin);
            context.setVariable("playerName", "<script>unsafe</script>");
            context.setVariable("telegram", "@fixture_user");
            context.setVariable("event", TournamentDto.builder().id(226L).clubNombre("15Cero Villa Crespo")
                    .fechaInicio(LocalDate.of(2026, 12, 27)).build());
            var html = engine.process("community/asado", context);
            assertThat(html).contains(label, "community-asado.js", "csrf.js", "noindex,nofollow");
            assertThat(html).doesNotContain("??asado", "th:attr=", "<script>unsafe</script>", "googleapis.com", "cdnjs.cloudflare.com");
            if (admin) {
                assertThat(html).contains("id=\"asado-register\"").doesNotContain("id=\"asado-form\"");
            } else {
                assertThat(html).containsPattern("<input[^>]*id=\"asado-telegram\"[^>]*required")
                        .contains("name=\"smallPortions\"", "name=\"standardPortions\"", "&lt;script&gt;unsafe&lt;/script&gt;")
                        .doesNotContain("id=\"asado-register\"");
            }
            var output = Path.of("target/asado-ui-qa"); Files.createDirectories(output);
            Files.writeString(output.resolve((admin ? "admin-" : "participant-") + language + ".html"), html);
        }
    }
}
