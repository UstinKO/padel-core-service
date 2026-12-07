package com.padle.core.application.registration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Последовательные номера пар в порядке регистраций, используемом на странице оплат. */
public final class RegistrationPairPositions {
    private RegistrationPairPositions() {}

    public record Entry(Long playerId, Long mainPlayerId, RegistrationStatus status) {
        public Long groupId() {
            return mainPlayerId == null ? playerId : mainPlayerId;
        }

        boolean displayed() {
            return status == RegistrationStatus.CONFIRMED || status == RegistrationStatus.PARTNER_INVITED;
        }
    }

    public static Map<Long, Integer> computeDisplayedPositions(List<Entry> orderedRegistrations) {
        var groups = orderedRegistrations.stream().filter(Entry::displayed).map(Entry::groupId).distinct().toList();
        return IntStream.range(0, groups.size()).boxed()
                .collect(Collectors.toMap(groups::get, index -> index + 1,
                        (first, duplicate) -> first, LinkedHashMap::new));
    }
}
