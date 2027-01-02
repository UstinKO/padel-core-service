package com.padle.core.padelcoreservice.config;

import com.padle.core.application.registration.PairSettlementService;
import com.padle.core.application.clubs.ClubAdministration;
import com.padle.core.application.identity.GuestClaimWorkflow;
import com.padle.core.application.identity.PlayerSignupCommand;
import com.padle.core.application.identity.PlayerDuplicateAudit;
import com.padle.core.application.identity.OrganizerProfiles;
import com.padle.core.application.identity.PlayingPreferences;
import com.padle.core.application.identity.PlayerPasswordReset;
import com.padle.core.application.identity.GuestProfileClaims;
import com.padle.core.application.identity.GuestProfileHistory;
import com.padle.core.application.identity.PasswordResetTokens;
import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.identity.ProfileMergePlayers;
import com.padle.core.application.identity.ProfileMergePreparation;
import com.padle.core.padelcoreservice.security.AccountDestination;
import com.padle.core.padelcoreservice.service.EmailService;
import org.springframework.beans.factory.annotation.Value;
import com.padle.core.application.registration.PlayerEventHistory;
import com.padle.core.application.registration.ParticipationReviews;
import com.padle.core.application.registration.TournamentParticipation;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.application.identity.PlayerProfileManagement;
import com.padle.core.application.identity.PlayerAdministration;
import com.padle.core.application.identity.AvailablePlayerPhone;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.annotation.Bean;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({PairSettlementService.class, ClubAdministration.class, PlayerSignupCommand.class, PlayerDuplicateAudit.class, OrganizerProfiles.class, PlayingPreferences.class, PlayerEventHistory.class, TournamentParticipation.class, ParticipationReviews.class})
class PlayerScenarioConfiguration {
    @Bean
    PlayerProfileManagement playerProfileManagement(TeamPlayoffWrites playoff, PlayerAdministration administration,
            PlayerContacts contacts, PlayerProfiles profiles, AvailablePlayerPhone phones, PasswordEncoder encoder,
            EmailService email, PairRegistrations pairs, TournamentNotificationService tournaments,
            MessageSource messages, PasswordResetTokens tokens, PlayerNamePolicy playerNames) {
        var credentials = new PlayerProfileManagement.Credentials() {
            public String encode(String raw) { return encoder.encode(raw); }
            public boolean matches(String raw, String encoded) { return encoder.matches(raw, encoded); }
        };
        var notices = new PlayerProfileManagement.Notices() {
            public void welcome(PlayerProfiles.Profile player) {
                email.sendWelcomeEmail(player.email(), player.nombre(), player.locale());
            }

            public void pairRegistered(View main, View partner, TournamentCard tournament) {
                tournaments.sendPairRegistrationEmails(main, partner, tournament);
            }
        };
        return new PlayerProfileManagement(playoff, administration, contacts, profiles, phones, credentials, notices,
                pairs, key -> messages.getMessage(key, null, LocaleContextHolder.getLocale()), tokens, playerNames);
    }

    @Bean
    TournamentParticipation.Decline declineParticipation(TournamentService tournaments) {
        return tournaments::declineParticipation;
    }

    @Bean
    PlayerEventHistory.Withdrawal eventWithdrawal(TournamentService tournaments) {
        return (eventId, playerId, version) -> tournaments.cancelRegistration(eventId, playerId, null, version);
    }

    @Bean
    PlayerPasswordReset playerPasswordReset(PlayerProfiles players, PasswordResetTokens tokens, PasswordEncoder encoder,
                                            EmailService email, @Value("${app.base-url}") String baseUrl) {
        return new PlayerPasswordReset(players, tokens, encoder::encode, (player, token, destination) -> {
            String url = baseUrl + "/recuperar-password?token=" + token + destination.flatMap(AccountDestination::safe)
                    .map(value -> "&destination=" + URLEncoder.encode(value, StandardCharsets.UTF_8)).orElse("");
            email.sendPasswordResetEmail(player.email(), player.nombre(), url, player.locale());
        });
    }


    @Bean
    GuestClaimWorkflow guestClaimWorkflow(PlayerProfiles players, PlayerContacts contacts, ProfileMergePlayers mergePlayers,
                                          GuestClaimContact claimContact, GuestProfileClaims claims,
                                          GuestProfileHistory history, PasswordResetTokens tokens,
                                          PasswordEncoder encoder, ProfileMergePreparation preparation) {
        return new GuestClaimWorkflow(players, contacts, mergePlayers, claimContact::url, claims, history, tokens,
                encoder::encode, preparation);
    }
}
