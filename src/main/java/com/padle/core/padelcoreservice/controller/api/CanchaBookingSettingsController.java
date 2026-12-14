package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Input;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Publication;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.View;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.CanchaBookingSettingsService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/tournaments/{eventId}/booking-settings")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER','OWNER','CLUB_ADMIN')")
@RequiredArgsConstructor
public class CanchaBookingSettingsController {
    private final CanchaBookingSettingsService settings;

    @ModelAttribute
    public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping
    public View read(@PathVariable long eventId, @AuthenticationPrincipal Owner owner) {
        return settings.read(eventId, owner);
    }

    @PostMapping("/preview")
    public View preview(@PathVariable long eventId, @Valid @RequestBody Input input, @AuthenticationPrincipal Owner owner) {
        return settings.preview(eventId, input, owner);
    }

    @PostMapping("/publish")
    public View publish(@PathVariable long eventId, @Valid @RequestBody Publication input,
                        @AuthenticationPrincipal Owner owner) {
        return settings.publish(eventId, input, owner);
    }

    @PutMapping
    public View save(@PathVariable long eventId, @Valid @RequestBody Input input, @AuthenticationPrincipal Owner owner) {
        return settings.save(eventId, input, owner);
    }
}
