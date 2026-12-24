package com.padle.core.application.marketing;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RegistrationAttributionJournal {
    void record(long registrationId, Optional<Long> actor, Optional<UUID> visitor, Instant recordedAt);
}
