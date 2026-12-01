package com.padle.core.application.identity;

import java.util.List;

/** Проверка изменяемых связей и служебных данных перед ручным переносом профиля. */
public interface ProfileMergePreparation {
    Plan inspect(long sourceId, long accountId);

    void lockHistory();

    void beforeTransfer(long sourceId, long accountId);

    void finish(long sourceId, long accountId, Plan plan, String sideChoice);

    record Plan(List<String> conflicts, List<String> differences, String revision, String audit) {}
}
