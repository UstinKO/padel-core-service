package com.padle.core.padelcoreservice.controller.api;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.JsonPathExpectationsHelper;

class AwardJsonContractTest {
    @Test void emptyBallotUsesAnExplicitNumericTypeForJsonPathLength() {
        new JsonPathExpectationsHelper("$.votes.length()")
                .assertValue("{\"votes\":[]}",0L);
    }
}
