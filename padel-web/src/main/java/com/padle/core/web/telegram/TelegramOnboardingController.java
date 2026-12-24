package com.padle.core.web.telegram;

import com.padle.core.application.telegram.TelegramPlayerAdapter;
import com.padle.core.web.admin.SignedInPlayer;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Locale;

@RestController
@RequiredArgsConstructor
public class TelegramOnboardingController {
    private final TelegramOnboardingActions onboarding;
    private final SignedInPlayer accounts;

    @ModelAttribute
    public void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        response.setHeader("Referrer-Policy","no-referrer");
    }

    @GetMapping("/api/players/me/telegram/onboarding")
    @PreAuthorize("hasRole('PLAYER')")
    public TelegramOnboardingActions.Review review(@RequestParam(defaultValue="") String request, HttpSession session, Authentication auth) {
        return onboarding.review(TelegramOnboardingSession.token(session,request),TelegramPlayerAdapter.from(accounts.player(auth)));
    }

    @PostMapping("/api/players/me/telegram/onboarding")
    @PreAuthorize("hasRole('PLAYER')")
    public TelegramOnboardingActions.Review confirm(@RequestParam(defaultValue="") String request, HttpSession session, Authentication auth, Locale locale) {
        return onboarding.stage(TelegramOnboardingSession.token(session,request),TelegramPlayerAdapter.from(accounts.player(auth)),locale);
    }
}
