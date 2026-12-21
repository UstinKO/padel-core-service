package com.padle.core.web.registration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PartnerRegistrationController {

    private static final Logger log = LoggerFactory.getLogger(PartnerRegistrationController.class);

    private final PartnerRegistrationLinks links;

    public PartnerRegistrationController(PartnerRegistrationLinks links) {
        this.links = links;
    }

    @GetMapping("/double-registration/complete")
    public String completePartnerRegistration(@RequestParam String token,
                                              RedirectAttributes redirectAttributes) {
        try {
            links.complete(token);
            redirectAttributes.addFlashAttribute("successMessage",
                    "¡Registro completado! Por favor confirma tu email para activar tu cuenta.");
        } catch (Exception e) {
            log.error("Error completing partner registration: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Error al completar el registro: " + e.getMessage());
        }
        return "redirect:/";
    }

    @GetMapping("/double-registration/accept-pair")
    public String acceptPairPage(@RequestParam String token, Model model) {
        model.addAttribute("token", token);
        return "accept-pair";
    }
}
