package com.padle.core.web.telegram;

import com.padle.core.web.telegram.CampaignModels.Action;
import com.padle.core.web.telegram.CampaignModels.Confirm;
import com.padle.core.web.telegram.CampaignModels.Prepare;
import com.padle.core.web.telegram.CampaignModels.Prepared;
import com.padle.core.web.telegram.CampaignModels.View;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/telegram/messages/campaigns")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
public class TelegramCampaignController {
    private final TelegramMessageAdministration messages;

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @PostMapping
    public Prepared prepare(@AuthenticationPrincipal Object principal, @Valid @RequestBody Prepare prepare) {
        return messages.prepare(principal, prepare);
    }

    @GetMapping
    public List<View> history(
            @AuthenticationPrincipal Object principal,
            @RequestParam(required = false) Long tournamentId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page) {
        return messages.history(principal, tournamentId, page);
    }

    @GetMapping("/{id}")
    public View get(@AuthenticationPrincipal Object principal, @PathVariable UUID id) {
        return messages.get(principal, id);
    }

    @PostMapping("/{id}/confirm")
    public View confirm(
            @AuthenticationPrincipal Object principal, @PathVariable UUID id, @Valid @RequestBody Confirm confirm) {
        return messages.confirm(principal, id);
    }

    @PostMapping("/{id}/test")
    public View test(
            @AuthenticationPrincipal Object principal, @PathVariable UUID id, @Valid @RequestBody Action action) {
        return messages.test(principal, id, action);
    }

    @PostMapping("/{id}/retry")
    public View retry(
            @AuthenticationPrincipal Object principal, @PathVariable UUID id, @Valid @RequestBody Action action) {
        return messages.retry(principal, id, action);
    }
}
