package com.padle.core.web.live;

import com.padle.core.web.event.PublicEventResponse.Format;

public sealed interface PublicLiveSnapshot permits PublicLiveDtos.King, PublicLiveDtos.Americano, PublicLiveDtos.Playoff, PublicLiveDtos.Pending {
    PublicLiveDtos.Metadata metadata();
    Format format();
}
