package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.application.community.AwardModels.Candidate;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Properties;
import java.util.List;
import java.util.Map;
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

class AwardTemplateTest {
    @ParameterizedTest
    @CsvSource({"ru,Номинанты сезона", "es,Nominados de la temporada", "en,Season nominees"})
    void rendersLocalizedPageWithRealLinksAndWithoutDemoData(String language,String label) throws Exception {
        var messages = new Properties();
        try (var input = getClass().getResourceAsStream("/i18n/messages_"+language+".properties")) {
            messages.load(new InputStreamReader(input,StandardCharsets.UTF_8));
        }
        var resolver=new ClassLoaderTemplateResolver();resolver.setPrefix("templates/");resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");
        var translations=new StandardMessageResolver();translations.setDefaultMessages(messages);
        var engine=new SpringTemplateEngine();engine.setTemplateResolver(resolver);engine.setMessageResolver(translations);
        var servlet=new MockServletContext();
        try(var application=new StaticWebApplicationContext()) {
            application.setServletContext(servlet);application.refresh();
            var exchange=JakartaServletWebApplication.buildApplication(servlet).buildExchange(new MockHttpServletRequest(servlet),new MockHttpServletResponse());
            var context=new WebContext(exchange,Locale.forLanguageTag(language));
            context.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,new ThymeleafEvaluationContext(application,new DefaultConversionService()));
            context.setVariable("returnPath","/community/awards/2026?lang="+language);
            context.setVariable("votingDeadline","26.12.2026 23:59");
            context.setVariable("awardCandidates",Map.of(
                    "STABILITY",List.of(new Candidate(208,"Awards <Target>")),
                    "OPPONENTS_NIGHTMARE",List.of(),
                    "DREAM_PARTNER",List.of(new Candidate(null,"Nikita Khvostikov","nikita-khvostikov")),
                    "WOMEN_PLAYER_YEAR",List.of(),"FIRE_ON_COURT",List.of()));
            var html=engine.process("community/awards",context);
            assertThat(html).contains(label,"/community/asado?lang="+language,"/torneo/226?lang="+language,"community-awards.js","20 000","26.12.2026 23:59");
            assertThat(html).doesNotContain("??yearend","th:text=","localStorage","const AWARDS","archive:A186","Предпросмотр","В макете");
            assertThat(html).contains("Awards &lt;Target&gt;","Nikita Khvostikov",messages.getProperty("yearend.loginToVote"),messages.getProperty("yearend.publicNoSuggestions"));
            assertThat(html.split("data-login",-1)).hasSize(6);
            assertThat(html).doesNotContain("Awards <Target>","type=\"radio\"");
            var output=Path.of("target/community-awards-qa");Files.createDirectories(output);Files.writeString(output.resolve(language+".html"),html);
            var admin=engine.process("community/awards-admin",context);
            assertThat(admin).contains("award-admission", "community-awards-admin.js", "results-category-template",
                    "results-refresh", "results-meta", messages.getProperty("yearend.resultsTitle"),
                    messages.getProperty("yearend.resultsPrivate"), messages.getProperty("yearend.resultsTied"),
                    messages.getProperty("yearend.breakdownToggle"), messages.getProperty("yearend.breakdownVoter"),
                    messages.getProperty("yearend.breakdownMismatch"), "data-breakdown-body")
                    .doesNotContain("??yearend", "th:text=");
            Files.writeString(output.resolve("admin-"+language+".html"), admin);
        }
    }
}
