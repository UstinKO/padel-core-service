package com.padle.core.application.conduct.kingofcourt;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;

/** Принимает события внутри транзакции проведения для публикации после её фиксации. */
public interface KingOfCourtNotifications {
    void resultSaved(Long kingId, Long roundId, Integer courtNumber, Result result);

    void roundCompleted(Long kingId, Integer roundNumber);

    void nextRoundStarted(Long kingId, Integer roundNumber);

    void tournamentFinished(Long kingId);

    void stateUpdated(Long kingId);
}
