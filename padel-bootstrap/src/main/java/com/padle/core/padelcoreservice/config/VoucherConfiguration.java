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

import java.time.Clock;
import java.util.Set;

@Configuration
@Import({VoucherPodium.class, VoucherPng.class})
public class VoucherConfiguration {
    @Bean
    VoucherService voucherService(VoucherPodium results, VoucherStore store, VoucherStore.Renderer renderer,
                                  ConductSnapshots locks, TournamentAccessLookup tournaments,
                                  @Value("${prizes.sixty.owner-ids:}") Set<Long> owners) {
        return new VoucherService(results, store, renderer, locks, tournaments, owners::contains, Clock.systemUTC());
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
