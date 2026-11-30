package com.padle.core.application.registration;

import java.util.Optional;

/** История обработанных предложений сыграть в паре. */
public interface PairProposalResponses {
    enum Response { DECLINED, ACCEPTED, PAIR_FORMED, EXPIRED }

    Optional<Response> find(String token);

    /** Сохраняет первый исход для токена предложения с префиксом PP_. */
    void record(String token, Response response);
}
