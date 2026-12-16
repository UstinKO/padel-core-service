package com.padle.core.web.telegram;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
@Conditional(TelegramMessagesPageController.TemplateAvailable.class)
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
public class TelegramMessagesPageController {
    private static final String VIEW = "admin/telegram-messages";

    private final TelegramMessageAdministration messages;

    @GetMapping("/admin/telegram/messages")
    public String global(@AuthenticationPrincipal Object principal, Model model) {
        messages.assertGlobalAccess(principal);
        model.addAttribute("audienceTournamentId", "");
        return VIEW;
    }

    @GetMapping("/admin/tournaments/{id}/telegram/messages")
    public String event(@PathVariable long id, @AuthenticationPrincipal Object principal, Model model) {
        messages.assertEventAccess(principal, id);
        model.addAttribute("audienceTournamentId", id);
        return VIEW;
    }

    static class TemplateAvailable implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return context.getResourceLoader().getResource("classpath:templates/" + VIEW + ".html").exists();
        }
    }
}
