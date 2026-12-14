package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.live.PublicLiveData;
import com.padle.core.application.conduct.live.PublicLiveData.Event;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.web.live.PublicLiveException;
import com.padle.core.web.live.PublicLiveReadAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicLiveAccess implements PublicLiveReadAccess {
    private final PublicLiveData data;

    @Override
    public Event readable(long eventId) {
        if (eventId < 1) {
            throw new PublicLiveException("LIVE_INVALID_ID");
        }
        return data.event(eventId)
                .filter(event -> event.active() && event.status() != TournamentStatus.BORRADOR)
                .orElseThrow(() -> new PublicLiveException("LIVE_EVENT_NOT_FOUND"));
    }
}
