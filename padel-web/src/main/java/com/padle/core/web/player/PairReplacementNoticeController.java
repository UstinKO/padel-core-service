package com.padle.core.web.player;

import com.padle.core.application.registration.PairReplacementNotices;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/players/me/pair-replacement-notices")
public class PairReplacementNoticeController {
    private final PairReplacementNotices notices;
    private final ParticipationPlayerAccess players;

    @GetMapping
    public ResponseEntity<List<PairReplacementNotices.Notice>> unread(@AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notices.unread(players.requirePlayerId(principal)));
    }

    @PostMapping("/{noticeId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable Long noticeId, @AuthenticationPrincipal Object principal) {
        notices.dismiss(players.requirePlayerId(principal), noticeId);
    }
}
