package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.history.ConductSnapshots;
import com.padle.core.application.tournament.TournamentAccessLookup;
import com.padle.core.application.vouchers.VoucherAwards.Document;
import com.padle.core.application.vouchers.VoucherPodium;
import com.padle.core.application.vouchers.VoucherService;
import com.padle.core.application.vouchers.VoucherStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import com.padle.core.integrations.vouchers.VoucherPng;
import tools.jackson.databind.ObjectMapper;

import com.padle.core.application.vouchers.VoucherChannels;
import com.padle.core.application.vouchers.VoucherDispatch;
import com.padle.core.application.vouchers.VoucherLog;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.notification.EmailDelivery;
import com.padle.core.integrations.scheduling.VoucherReminderJobs;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;
import java.util.function.Supplier;
import java.time.Clock;
import java.util.Set;

@Configuration
@Import({VoucherPodium.class, VoucherPng.class})
public class VoucherConfiguration {
    @Bean
    VoucherService voucherService(VoucherPodium results, VoucherStore store, VoucherStore.Renderer renderer,
                                  ConductSnapshots locks, TournamentAccessLookup tournaments,
                                  VoucherStore.Templates templates) {
        return new VoucherService(results, store, renderer, locks, tournaments, templates, Clock.systemUTC());
    }

    @Bean
    VoucherStore.Templates voucherTemplates(@Value("${prizes.sixty.owner-ids:}") Set<Long> owners) {
        return owners::contains;
    }

    @Bean
    VoucherChannels voucherChannels(PlayerProfiles profiles, PlayerTelegramConnections connections,
            PlayerTelegramDelivery.Access access, PlayerTelegramDelivery telegram, PlayerTelegramApi api,
            EmailDelivery mail, VoucherLog log, MessageSource messages,
            @Value("${prizes.delivery.telegram-enabled:false}") boolean bot,
            @Value("${prizes.delivery.reminders-enabled:false}") boolean reminders,
            @Value("${prizes.delivery.email-enabled:false}") boolean email) {
        return new VoucherChannels(profiles, connections, access, telegram, api, mail,
                new VoucherChannels.Settings(bot, reminders, email), log, doc -> {
                    var locale = Locale.forLanguageTag(doc.line().language());
                    var text = messages.getMessage("prize.reminder.text", new Object[] {
                            doc.line().winner().name(), doc.line().amount().toPlainString(),
                            doc.snapshot().expires().toString(), doc.code().toString()
                    }, locale);
                    return text + "\n\n" + doc.orderingText();
                });
    }

    @Bean
    VoucherDispatch voucherDispatch(VoucherService vouchers, VoucherChannels channels, VoucherLog log,
                                    PlatformTransactionManager manager) {
        var transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new VoucherDispatch(vouchers, channels, log, new VoucherDispatch.Boundary() {
            public <T> T isolated(Supplier<T> work) {
                return transaction.execute(status -> work.get());
            }
        }, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "prizes.delivery.reminders-enabled", havingValue = "true")
    VoucherReminderJobs voucherReminderJobs(VoucherDispatch dispatch) {
        return new VoucherReminderJobs(dispatch);
    }

    @Bean
    VoucherStore.Codec voucherCodec(ObjectMapper json) {
        return new VoucherStore.Codec() {
            public String write(Document document) {
                return json.writeValueAsString(document);
            }

            public Document read(String value) {
                return json.readValue(value, Document.class);
            }
        };
    }
}
