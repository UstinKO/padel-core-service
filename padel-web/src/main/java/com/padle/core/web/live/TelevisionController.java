package com.padle.core.web.live;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TelevisionController {
    private final Television television;

    public TelevisionController(Television television) {
        this.television = television;
    }

    @GetMapping("/api/public/events/{eventId}/television")
    public ResponseEntity<TelevisionSnapshot> snapshot(@PathVariable long eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(television.snapshot(eventId));
    }
}
