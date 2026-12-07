package com.padle.core.application.identity;

import java.time.LocalDateTime;
import java.util.List;

public interface ProfileMergePlayers {

    /** Блокирует в порядке ID и читает актуальное состояние в транзакции вызывающего сценария. */
    List<PlayerProfiles.Profile> lockProfiles(List<Long> ids);

    /** Освобождает контакты источника до присвоения их основному аккаунту. */
    void retire(long sourceId, String passwordHash, LocalDateTime changedAt);

    void updateMergedProfile(long accountId, String phone, String telegram, PlayingSide side);

    void activate(long playerId, String email, String passwordHash, LocalDateTime changedAt);
}
