package com.padle.core.padelcoreservice.config;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.CanchaBookingEditor;
import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaSiteBookings;
import com.padle.core.application.registration.IndividualEnrollment;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.registration.CanchaBookingStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Configuration
public class CanchaBookingConfiguration {
    @Bean
    public CanchaBookingLifecycle canchaBookingLifecycle(CanchaBookingStore store) {
        return new CanchaBookingLifecycle(store, Clock.systemUTC());
    }

    @Bean
    CanchaBookingEditor canchaBookingEditor(CanchaBookingStore store, TournamentCardStore events,
            CanchaSiteBookingProperties site, PlayerTelegramTariffProperties telegram) {
        return new CanchaBookingEditor(store, events, site.enabled() && telegram.enabled() && !telegram.pilotEnabled());
    }

    @Bean
    CanchaSiteBookings canchaSiteBookings(TournamentCardStore events, TournamentRegistrations registrations,
            PlayerProfiles players, CanchaBookingStore store, CanchaBookingLifecycle pricing, IndividualEnrollment enrollment,
            CanchaSiteBookingProperties site, PlayerTelegramTariffProperties telegram) {
        Cache<UUID, CanchaSiteBookings.Draft> drafts = CacheBuilder.newBuilder().maximumSize(2048)
                .expireAfterWrite(15, TimeUnit.MINUTES).build();
        return new CanchaSiteBookings(events, registrations, players, store, pricing, enrollment,
                site.enabled(), telegram::familyHintFor, new CanchaSiteBookings.Drafts() {
                    public void put(UUID token, CanchaSiteBookings.Draft draft) { drafts.put(token, draft); }
                    public Optional<CanchaSiteBookings.Draft> get(UUID token) {
                        return Optional.ofNullable(drafts.getIfPresent(token));
                    }
                });
    }
}
