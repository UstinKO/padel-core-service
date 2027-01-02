package com.padle.core.padelcoreservice.security.oauth2;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;
import java.util.List;

public final class PendingPlayerNameFilter extends OncePerRequestFilter {
    private static final Set<String> ALLOWED = Set.of("/players/oauth2/name", "/api/oauth2/name", "/api/public/player-name-policy", "/login", "/logout", "/error",
            "/oauth2/authorization/google", "/login/oauth2/code/google");
    private static final List<String> ASSETS = List.of("/css/", "/js/", "/images/", "/fonts/", "/favicon");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        var path = request.getRequestURI().substring(request.getContextPath().length());
        if (authentication == null || !(authentication.getPrincipal() instanceof PendingPlayerName)
                || ALLOWED.contains(path) || ASSETS.stream().anyMatch(path::startsWith)) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Cache-Control", "no-store");
        if (path.startsWith("/api/") || !"GET".equals(request.getMethod())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        } else {
            response.sendRedirect(request.getContextPath() + "/players/oauth2/name");
        }
    }

}
