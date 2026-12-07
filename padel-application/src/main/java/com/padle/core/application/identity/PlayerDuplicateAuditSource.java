package com.padle.core.application.identity;

import java.util.List;
import java.util.Set;

public interface PlayerDuplicateAuditSource {
    Snapshot snapshot();

    record Snapshot(List<PlayerProfiles.Profile> profiles, Set<Long> partnerInviteCreatedIds) {}
}
