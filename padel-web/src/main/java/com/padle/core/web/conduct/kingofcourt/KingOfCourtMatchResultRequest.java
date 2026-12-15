package com.padle.core.web.conduct.kingofcourt;

import jakarta.validation.constraints.NotNull;

import java.util.List;

public record KingOfCourtMatchResultRequest(
        @NotNull Long roundId,
        @NotNull Integer courtNumber,
        @NotNull List<Long> winners,
        @NotNull List<Long> losers,
        @NotNull Integer winnersScore,
        @NotNull Integer losersScore,
        Boolean manualWinners) {

    public boolean assignedPairRequired() {
        return Boolean.FALSE.equals(manualWinners);
    }
}
