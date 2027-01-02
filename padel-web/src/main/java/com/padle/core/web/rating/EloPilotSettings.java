package com.padle.core.web.rating;

import java.nio.file.Path;
import java.util.Set;

public interface EloPilotSettings {
    boolean enabled();
    Set<Long> playerIds();
    Path snapshot();
}
