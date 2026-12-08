package com.padle.core.padelcoreservice.controller.view.americano;

import com.padle.core.padelcoreservice.service.TelevisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import jakarta.servlet.http.HttpServletResponse;

@Controller
@RequiredArgsConstructor
public class TelevisionViewController {
    private final TelevisionService television;
    private final ResourceLoader resources;

    @GetMapping("/tournaments/team-playoff/{eventId}/tv")
    public String view(@PathVariable long eventId, Model model, HttpServletResponse response) {
        var snapshot = television.snapshot(eventId);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!resources.getResource("classpath:templates/tournaments/team-playoff/tv.html").exists()) {
            return "redirect:/tournaments/team-playoff/" + eventId;
        }
        model.addAttribute("television", snapshot);
        return "tournaments/team-playoff/tv";
    }
}
