package com.padle.core.application.admin;

import com.padle.core.application.registration.PairSettlements.Settlement;
import java.util.List;
import java.util.UUID;

public interface AdminPairSettlements {
    record Pair(UUID bookingId, String participants) {}

    record LegacyBooker(Long playerId, String playerName, String participants) {}

    List<Pair> confirmedPairs(Long tournamentId, boolean noShowOnly);

    List<LegacyBooker> legacyBookers(Long tournamentId);

    void recordNoShow(Long tournamentId, UUID bookingId, Long ownerId);

    void recordPaidReplacement(Long tournamentId, UUID bookingId, UUID replacementId, Long ownerId);

    List<Settlement> settlements(Long tournamentId);

    void verifyLegacyBooker(Long tournamentId, Long playerId, Long ownerId);
}
