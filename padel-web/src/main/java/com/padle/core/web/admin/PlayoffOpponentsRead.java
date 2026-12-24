package com.padle.core.web.admin;

import com.padle.core.web.live.PlayoffOpponentSources;

public interface PlayoffOpponentsRead {
    PlayoffOpponentSources read(long eventId);
}
