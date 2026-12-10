package com.padle.core.web.live;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public")
public class PublicLiveController {
    private final PublicLive live;

    public PublicLiveController(PublicLive live) {
        this.live = live;
    }

    @GetMapping("/events/{eventId}/live")
    public ResponseEntity<PublicLiveSnapshot> snapshot(@PathVariable long eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(live.snapshot(eventId));
    }

    @GetMapping("/king-of-court/{kingId}/live")
    public ResponseEntity<PublicLiveSnapshot> king(@PathVariable long kingId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(live.kingAlias(kingId));
    }
}
