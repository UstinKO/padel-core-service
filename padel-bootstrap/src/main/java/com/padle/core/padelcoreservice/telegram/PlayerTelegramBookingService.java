package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.telegram.TelegramBooking;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.config.PlayerTelegramBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.application.registration.TournamentLevelPolicy;
import com.padle.core.padelcoreservice.service.TournamentService;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlayerTelegramBookingService extends TelegramBooking {
    public PlayerTelegramBookingService(PlayerTelegramBookingStatistics statistics, PlayerTelegramTariffs tariffs,
            PublicTournamentCatalog catalog, TournamentCardStore tournaments, TournamentRegistrations registrations,
            TournamentService commands, PlayerProfiles players, PlayerTelegramConnections connections,
            PlayerTelegramAccess access, PlayerTelegramMenuProperties menu, PlayerTelegramBookingProperties booking,
            PlayerTelegramProperties telegram) {
        super(statistics, tariffs, catalog, tournaments, registrations, registration(commands), players,
                connections, access, player -> menu.allows(player) && booking.allows(player),
                value -> signature(telegram, value));
    }

    private static Registration registration(TournamentService commands) {
        return new Registration() {
            @Override
            public boolean levelAllowed(TournamentType type, Nivel category, Nivel playerLevel) {
                return TournamentLevelPolicy.evaluate(type, category, playerLevel).verdict() == TournamentLevelPolicy.Verdict.ALLOWED;
            }

            @Override
            public Saved register(long eventId, long playerId) {
                return saved(commands.registerPlayerFromTelegram(eventId, playerId));
            }

            @Override
            public Saved register(long eventId, long playerId, CanchaBookingPricing.Quote quote) {
                return saved(commands.registerPlayerFromTelegramWithPrice(eventId, playerId, quote));
            }
        };
    }

    private static Saved saved(TournamentRegistrationDto dto) {
        return new Saved(dto.getId(), dto.getCancellationVersion(), dto.getStatus(), dto.getWaitlistPosition());
    }

    @Override
    @Timed(name = "telegram.booking.catalog.time", tags = {"operation=catalog"})
    public Page page(long userId, Category category, int page) {
        return super.page(userId, category, page);
    }

    @Override
    @Transactional
    @Timed(name = "telegram.booking.register.time", tags = {"operation=register"})
    public Result register(long userId, long eventId, long issued, String signature) {
        return super.register(userId, eventId, issued, signature);
    }

    private static String signature(PlayerTelegramProperties telegram, String value) {
        if (telegram.botToken().isBlank()) throw new Unavailable();
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(telegram.botToken().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            var digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 16));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Не удалось подписать действие записи", exception);
        }
    }

}
