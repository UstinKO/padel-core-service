package com.padle.core.application.registration;

import java.util.List;

/** Уведомления снятого партнёра со снимком имён на момент замены. */
public interface PairReplacementNotices {
    record NewNotice(long playerId, long tournamentId, String tournamentName, String bookerName, String replacementName) {}
    record Notice(long id, String tournamentName, String bookerName, String replacementName) {}

    Notice record(NewNotice notice);

    /** До 20 открытых уведомлений игрока, начиная с последнего. */
    List<Notice> unread(long playerId);

    void dismiss(long playerId, long noticeId);
}
