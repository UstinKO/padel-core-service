package com.padle.core.application.conduct.history;

/** Ссылка на созданный или изменённый объект, позицию которого история определяет после flush. */
public interface ConductResultTarget {
    Long getId();

    ConductSubject conductSubject();
}
