package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.web.player.OrganizerParticipationController;
import com.padle.core.web.player.PlayerParticipationController;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice(assignableTypes = {PlayerParticipationController.class, OrganizerParticipationController.class})
class ParticipationCacheAdvice {
    @ModelAttribute
    void noStore(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }
}
