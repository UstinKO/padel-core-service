package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.live.TelevisionSnapshot;
import com.padle.core.padelcoreservice.service.TelevisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class TelevisionController {
    private final TelevisionService television;

    @GetMapping("/api/public/events/{eventId}/television")
    public ResponseEntity<TelevisionSnapshot> snapshot(@PathVariable long eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(television.snapshot(eventId));
    }
}
