package com.padle.core.padelcoreservice.security;

import com.padle.core.application.diagnostics.RequestCorrelation;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Короткий сквозной идентификатор на один HTTP-запрос — кладётся в MDC, чтобы на него
 * можно было сослаться в структурированных Telegram-алертах (logging/StructuredAlert)
 * и в Loki JSON-логах (плейсхолдер %X{requestId:-} в logback-spring.xml).
 * Servlet-фильтр выполняется до Spring Session и Spring Security.
 */
@Component
@Order(SessionRepositoryFilter.DEFAULT_ORDER - 1)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = RequestCorrelation.MDC_KEY;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        MDC.put(MDC_KEY, UUID.randomUUID().toString().substring(0, 8));
        try {
            filterChain.doFilter(request, response);
        } finally {
            // Поток Tomcat переиспользуется для следующего запроса — без явной очистки
            // requestId "утечёт" в логи, не относящиеся к этому запросу.
            MDC.remove(MDC_KEY);
        }
    }
}
