package com.padle.core.web.telegram;

import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.web.admin.TelegramInvitations;
import java.util.Locale;
import java.util.UUID;

public interface TelegramOnboardingActions extends TelegramInvitations {
    record Review(String state, String playerName, String botUrl) {}
    boolean available();
    UUID requestId(String token);
    Review review(String token, TelegramPlayer player);
    Review stage(String token, TelegramPlayer player, Locale locale);
}
