package com.padle.core.web.registration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.stereotype.Controller;

import java.util.Locale;

// Self-service действия из email для резервной заявки без партнёра — без логина,
// по токену (аналогично /waitlist/confirm). Переиспользует общий шаблон waitlist-confirmation.
@Controller
@RequestMapping("/reserva/accion")
public class ReserveActionController {

    private static final Logger log = LoggerFactory.getLogger(ReserveActionController.class);

    private final ReserveActions actions;
    private final MessageSource messageSource;

    public ReserveActionController(ReserveActions actions, MessageSource messageSource) {
        this.actions = actions;
        this.messageSource = messageSource;
    }

    @GetMapping("/confirmar")
    public String confirmarActualidad(@RequestParam String token, Model model, Locale locale) {
        try {
            actions.confirmReserveStillActive(token);
            model.addAttribute("type", "success");
            model.addAttribute("message", messageSource.getMessage("reserve.action.confirm.success", null, locale));
        } catch (ReserveActions.Rejected e) {
            log.info("Reserve confirm-still-active link not eligible: {}", e.getMessage());
            model.addAttribute("type", "error");
            model.addAttribute("message", messageSource.getMessage("reserve.action.link_invalid", null, locale));
        }
        return "waitlist-confirmation";
    }

    @GetMapping("/cancelar")
    public String cancelarPagina(@RequestParam String token, Model model, Locale locale) {
        try {
            model.addAttribute("preview", actions.previewReserveCancellation(token));
            model.addAttribute("token", token);
            return "reserve-cancel-confirm";
        } catch (ReserveActions.Rejected e) {
            log.info("Reserve cancel link not eligible: {}", e.getMessage());
            model.addAttribute("type", "error");
            model.addAttribute("message", messageSource.getMessage("reserve.action.link_invalid", null, locale));
            return "waitlist-confirmation";
        }
    }

    @PostMapping("/cancelar")
    public String cancelar(@RequestParam String token, RedirectAttributes redirectAttributes, Locale locale) {
        try {
            actions.cancelReserveByToken(token);
            redirectAttributes.addFlashAttribute("type", "success");
            redirectAttributes.addFlashAttribute("message",
                    messageSource.getMessage("reserve.action.cancel.success", null, locale));
        } catch (ReserveActions.Rejected e) {
            log.info("Reserve cancel failed: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("type", "error");
            redirectAttributes.addFlashAttribute("message", messageSource.getMessage("reserve.action.link_invalid", null, locale));
        }
        return "redirect:/reserva/accion/resultado";
    }

    @GetMapping("/resultado")
    public String resultado() {
        return "waitlist-confirmation";
    }
}
