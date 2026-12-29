package com.padle.core.application.identity;

import java.util.List;

/** Приватная инвентаризация: контракт не содержит команд изменения профиля. */
public interface PlayerNameInventory {
    Snapshot read();

    record Snapshot(List<Profile> profiles, List<DetachedCandidate> detachedCandidates) {}
    record Profile(long id, String firstName, String lastName, boolean active, boolean guest,
                   boolean merged, long registrations) {}
    record DetachedCandidate(int year, String category, String key, String displayName) {}
}
