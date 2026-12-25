package com.padle.core.web.admin;

public interface TelegramInvitations {
    record Invitation(boolean available, String url) {}

    Invitation invitation();

    Invitation siteInvitation();
}
