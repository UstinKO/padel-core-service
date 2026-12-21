package com.padle.core.web.telegram;

import com.padle.core.web.telegram.CampaignModels.Translated;
import com.padle.core.web.telegram.TelegramAudienceModels.Audience;
import com.padle.core.web.telegram.TelegramAudienceModels.Preview;
import com.padle.core.web.telegram.TelegramAudienceModels.Selection;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/telegram/messages")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
public class TelegramMessagePreviewController {
    private final TelegramMessageAdministration messages;

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/audience")
    public Audience audience(@AuthenticationPrincipal Object principal, @RequestParam(required = false) Long tournamentId) {
        return messages.audience(principal, tournamentId);
    }

    @PostMapping("/translations")
    public Translated translate(@AuthenticationPrincipal Object principal, @Valid @RequestBody Selection selection) {
        return messages.translate(principal, selection);
    }

    @PostMapping("/preview")
    public Preview preview(@AuthenticationPrincipal Object principal, @Valid @RequestBody Selection selection) {
        return messages.preview(principal, selection);
    }
}
