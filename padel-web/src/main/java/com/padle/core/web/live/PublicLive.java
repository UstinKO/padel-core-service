package com.padle.core.web.live;

public interface PublicLive {
    PublicLiveSnapshot snapshot(long eventId);

    PublicLiveSnapshot kingAlias(long kingId);
}
