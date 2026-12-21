package com.padle.core.web.legal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.Year;

@Controller
public class LegalController {
    private static final Logger log = LoggerFactory.getLogger(LegalController.class);

    @GetMapping("/terminos")
    public String terminos(Model model) {
        log.info("Accediendo a Términos y Condiciones");
        model.addAttribute("year", Year.now().getValue());
        return "legal/terminos";
    }

    @GetMapping("/privacidad")
    public String privacidad(Model model) {
        log.info("Accediendo a Política de Privacidad");
        model.addAttribute("year", Year.now().getValue());
        return "legal/privacidad";
    }

    @GetMapping("/cookies")
    public String cookies(Model model) {
        log.info("Accediendo a Política de Cookies");
        model.addAttribute("year", Year.now().getValue());
        return "legal/cookies";
    }
}
