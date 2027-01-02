package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.PairProposalResponses.Response;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class PairProposalResponsesIntegrationTest {
    @Autowired PairProposalResponses responses;
    @Autowired JdbcClient jdbc;

    @ParameterizedTest
    @EnumSource(Response.class)
    void existingAnswerAndTimestampSurviveAnotherResponse(Response original) {
        String token = "PP_" + UUID.randomUUID();
        var answeredAt = OffsetDateTime.parse("2025-04-15T11:45:00Z");
        jdbc.sql("""
                INSERT INTO pair_proposal_responses_db(token, response, responded_at)
                VALUES (:token, :response, :time)
                """).param("token", token).param("response", original.name()).param("time", answeredAt).update();

        responses.record(token, original == Response.DECLINED ? Response.ACCEPTED : Response.DECLINED);

        assertThat(responses.find(token)).contains(original);
        assertThat(jdbc.sql("SELECT responded_at FROM pair_proposal_responses_db WHERE token = :token")
                .param("token", token).query(OffsetDateTime.class).single()).isEqualTo(answeredAt);
    }

    @Test
    void newAnswerRollsBackWithRegistrationTransaction() {
        String token = "PP_" + UUID.randomUUID();
        assertThat(responses.find(token)).isEmpty();
        responses.record(token, Response.ACCEPTED);
        responses.record(token, Response.PAIR_FORMED);
        assertThat(responses.find(token)).contains(Response.ACCEPTED);

        TestTransaction.flagForRollback();
        TestTransaction.end();
        assertThat(responses.find(token)).isEmpty();
    }

    @Test
    void ignoresMissingAndOtherRegistrationTokens() {
        String other = "REG_" + UUID.randomUUID();
        responses.record(null, Response.EXPIRED);
        responses.record(other, Response.EXPIRED);
        assertThat(responses.find(other)).isEmpty();
    }
}
