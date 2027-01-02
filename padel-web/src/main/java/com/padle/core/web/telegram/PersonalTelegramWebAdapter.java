package com.padle.core.web.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramOnboarding;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ContactPreference;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Link;
import com.padle.core.padelcoreservice.telegram.TelegramModels.LinkStatus;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PersonalTelegramWebAdapter implements PlayerTelegramLinkActions, TelegramOnboardingActions {
    private final PlayerTelegramLinks links;
    private final PlayerTelegramOnboarding onboarding;

    @Override public LinkStatus status(TelegramPlayer player) { return status(links.status(player)); }

    @Override public Link issue(TelegramPlayer player, Locale locale) {
        var link = account(() -> links.issue(player, locale));
        return new Link(link.url(), link.expiresAt());
    }

    @Override public LinkStatus preference(TelegramPlayer player, ContactPreference preference) {
        return status(account(() -> links.preference(player, Preference.valueOf(preference.name()))));
    }

    @Override public LinkStatus invitation(TelegramPlayer player, boolean dismissed) {
        return status(account(() -> links.invitation(player, dismissed)));
    }

    private static LinkStatus status(PlayerTelegramLinks.LinkStatus value) {
        return new LinkStatus(value.available(), value.connected(), ContactPreference.valueOf(value.preference().name()),
                value.eligible(), value.invitationDismissed());
    }

    @Override public boolean available() { return onboarding.available(); }

    @Override public UUID requestId(String token) { return account(() -> onboarding.requestId(token)); }

    @Override public Review review(String token, TelegramPlayer player) {
        return review(account(() -> onboarding.review(token, player)));
    }

    @Override public Review stage(String token, TelegramPlayer player, Locale locale) {
        return review(account(() -> onboarding.stage(token, player, locale)));
    }

    @Override public Invitation invitation() { return invitation(onboarding.invitation()); }

    @Override public Invitation siteInvitation() { return invitation(onboarding.siteInvitation()); }

    private static Review review(PlayerTelegramOnboarding.Review value) {
        return new Review(value.state(), value.playerName(), value.botUrl());
    }

    private static Invitation invitation(PlayerTelegramOnboarding.Invitation value) {
        return new Invitation(value.available(), value.url());
    }

    private static <T> T account(Supplier<T> command) {
        try {
            return command.get();
        } catch (AccountOperationRejected failure) {
            throw new AccountException(HttpStatus.CONFLICT, failure.getMessage());
        }
    }
}
