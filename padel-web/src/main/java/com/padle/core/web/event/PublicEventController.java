package com.padle.core.web.event;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/events")
public class PublicEventController {
    private final PublicEvent service;

    public PublicEventController(PublicEvent service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    public ResponseEntity<PublicEventResponse> details(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.event(id));
    }
}
