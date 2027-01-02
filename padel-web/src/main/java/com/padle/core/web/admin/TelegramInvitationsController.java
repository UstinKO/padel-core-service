package com.padle.core.web.admin;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class TelegramInvitationsController {
    private final TelegramInvitations onboarding;

    @ModelAttribute
    public void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping("/api/admin/telegram/invitation")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER','OWNER','CLUB_ADMIN','ADMIN')")
    public TelegramInvitations.Invitation invitation() { return onboarding.invitation(); }

    @GetMapping("/api/admin/telegram/site-invitation")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER','OWNER','CLUB_ADMIN','ADMIN')")
    public TelegramInvitations.Invitation siteInvitation() { return onboarding.siteInvitation(); }

}
