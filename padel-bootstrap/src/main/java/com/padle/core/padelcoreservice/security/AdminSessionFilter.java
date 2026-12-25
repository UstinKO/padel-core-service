package com.padle.core.padelcoreservice.security;

import com.padle.core.padelcoreservice.model.Owner;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

public class AdminSessionFilter extends OncePerRequestFilter {
    private final ObjectProvider<AdminSessionPolicy> policies;
    private final AccountResponses responses;
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();

    public AdminSessionFilter(ObjectProvider<AdminSessionPolicy> policies, AccountResponses responses) {
        this.policies = policies;
        this.responses = responses;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var policy = policies.getIfAvailable();
        var session = request.getSession(false);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (policy != null && session != null && auth != null && auth.getPrincipal() instanceof Owner owner) {
            if (policy.valid(session, owner)) {
                var grant = (AdminSessionPolicy.Grant) session.getAttribute(AdminSessionPolicy.GRANT);
                response.setHeader("X-Admin-Session-Expires-At", Long.toString(grant.expiresAt().toEpochMilli()));
                chain.doFilter(request, response);
                return;
            }
            logout.logout(request, response, auth);
            response.setHeader("Cache-Control", "no-store");
            if (request.getRequestURI().startsWith("/api/") || AccountResponses.wantsJson(request)
                    || !"GET".equals(request.getMethod())) {
                responses.error(request, response, HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
            } else {
                var destination = AccountDestination.safe(request.getRequestURI()).orElse("/admin");
                response.sendRedirect("/login?expired=true&destination="
                        + URLEncoder.encode(destination, StandardCharsets.UTF_8));
            }
            return;
        }
        chain.doFilter(request, response);
    }
}
