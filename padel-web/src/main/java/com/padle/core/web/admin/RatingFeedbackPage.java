package com.padle.core.web.admin;

import com.padle.core.application.elo.EloPilotFeedback;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@ConditionalOnProperty(name = "app.rating.pilot.feedback-enabled", havingValue = "true")
@RequiredArgsConstructor
public class RatingFeedbackPage {
    private final RatingFeedbackHeaders access;
    private final EloPilotFeedback repository;

    @GetMapping("/admin/rating-feedback")
    public String inbox(@RequestParam(required = false) Long before, Model model, HttpServletResponse response) {
        access.protectResponse(response);
        var entries = repository.latest(before);
        model.addAttribute("entries", entries);
        model.addAttribute("nextBefore", entries.size() == 50 ? entries.get(entries.size() - 1).id() : null);
        return "admin/rating-feedback";
    }
}
