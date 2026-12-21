package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/participacion")
public class ParticipationLinkController {
    private final ParticipationLinkActions participation;
    private final MessageSource messages;

    public ParticipationLinkController(ParticipationLinkActions participation, MessageSource messages) {
        this.participation = participation;
        this.messages = messages;
    }

    @ModelAttribute
    public void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        // Сохраняем Origin для отправки формы внутри сайта, скрывая ссылку от внешних адресов.
        response.setHeader("Referrer-Policy", "same-origin");
    }

    @GetMapping("/{id}")
    public String view(@PathVariable UUID id, Authentication auth, Model model, RedirectAttributes redirect) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            redirect.addAttribute("destination", "/participacion/" + id);
            return "redirect:/login";
        }
        try {
            model.addAttribute("request", participation.review(id, auth));
            // Ссылка остаётся безопасной при отдельном выпуске серверной части.
            if (new ClassPathResource("templates/participation-response.html").exists()) {
                return "participation-response";
            }
            model.addAttribute("message", message("participation.cabinet"));
        } catch (ParticipationLinkActions.Rejected exception) {
            model.addAttribute("message", message("account.PARTICIPATION_REQUEST_NOT_FOUND"));
        }
        model.addAttribute("type", "warning");
        return "waitlist-confirmation";
    }

    @PostMapping("/{id}")
    public String answer(@PathVariable UUID id, @RequestParam Decision decision,
                         Authentication auth, RedirectAttributes redirect) {
        try {
            participation.answer(id, decision, auth);
        } catch (ParticipationLinkActions.Rejected exception) {
            redirect.addFlashAttribute("responseError", message("account." + exception.getMessage()));
        }
        return "redirect:/participacion/" + id;
    }

    private String message(String key) {
        return messages.getMessage(key, null, LocaleContextHolder.getLocale());
    }
}
