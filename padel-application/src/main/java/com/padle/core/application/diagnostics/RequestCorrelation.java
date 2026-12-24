package com.padle.core.application.diagnostics;

/** Имя идентификатора одного HTTP-запроса в MDC. */
public final class RequestCorrelation {
    public static final String MDC_KEY = "requestId";

    private RequestCorrelation() { }
}
