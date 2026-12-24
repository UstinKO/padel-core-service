package com.padle.core.web.telegram;

import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ContactPreference;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Link;
import com.padle.core.padelcoreservice.telegram.TelegramModels.LinkStatus;
import java.util.Locale;

public interface PlayerTelegramLinkActions {
    LinkStatus status(TelegramPlayer player);
    Link issue(TelegramPlayer player, Locale locale);
    LinkStatus preference(TelegramPlayer player, ContactPreference preference);
    LinkStatus invitation(TelegramPlayer player, boolean dismissed);
}
