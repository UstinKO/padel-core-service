package com.padle.core.web.live;

import com.padle.core.application.conduct.live.PublicLiveData.Event;

public interface PublicLiveReadAccess {
    Event readable(long eventId);
}
