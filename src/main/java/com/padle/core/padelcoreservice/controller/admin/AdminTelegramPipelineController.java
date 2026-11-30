package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.telegram.TelegramPipelineControl;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/telegram-pipeline")
@RequiredArgsConstructor
@Slf4j
public class AdminTelegramPipelineController {

    private final TelegramPipelineControl telegramPipelineControl;

    @GetMapping
    public String show(Model model, @AuthenticationPrincipal Owner owner) {
        if (!owner.isSuperAdmin()) {
            return "redirect:/admin";
        }
        model.addAttribute("paused", telegramPipelineControl.isPaused());
        return "admin/telegram-pipeline";
    }

    @PostMapping("/toggle")
    public String toggle(@AuthenticationPrincipal Owner owner, RedirectAttributes redirectAttributes) {
        if (!owner.isSuperAdmin()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "No tienes permiso para cambiar el estado del pipeline");
            return "redirect:/admin";
        }
        boolean paused = telegramPipelineControl.togglePaused(owner.getEmail());
        log.info("Telegram-конвейер: paused={} (изменил {})", paused, owner.getEmail());
        redirectAttributes.addFlashAttribute("successMessage",
                paused ? "Pipeline de Telegram pausado" : "Pipeline de Telegram reanudado");
        return "redirect:/admin/telegram-pipeline";
    }
}
