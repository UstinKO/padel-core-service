package com.padle.core.padelcoreservice.security.oauth2;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PendingPlayerNameFilterTest {
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void restrictsPendingSessionAndRespectsContextPath() throws Exception {
        var pending = new PendingPlayerName("fixture@example.com", "google", "Иван", "Иванов", Instant.now());
        SecurityContextHolder.getContext().setAuthentication(
                new OAuth2AuthenticationToken(pending, pending.getAuthorities(), "google"));
        var filter = new PendingPlayerNameFilter();
        for (String path : new String[]{"/api/players/me", "/players/dashboard", "/api/oauth2/name"}) {
            var request = new MockHttpServletRequest("GET", "/padel" + path);
            request.setContextPath("/padel");
            var response = new MockHttpServletResponse();
            var chain = mock(jakarta.servlet.FilterChain.class);
            filter.doFilter(request, response, chain);
            if (path.equals("/api/oauth2/name")) {
                verify(chain).doFilter(request, response);
            } else if (path.startsWith("/api/")) {
                assertThat(response.getStatus()).isEqualTo(403);
                verifyNoInteractions(chain);
            } else {
                assertThat(response.getRedirectedUrl()).isEqualTo("/padel/players/oauth2/name");
                verifyNoInteractions(chain);
            }
        }
    }

    @Test
    void pendingLoginDoesNotIssueTokensOrRememberMe() throws Exception {
        var remember = mock(org.springframework.security.web.authentication.RememberMeServices.class);
        var tokens = mock(com.padle.core.padelcoreservice.security.JwtService.class);
        var pending = new PendingPlayerName("fixture@example.com", "google", "Иван", "Иванов", Instant.now());
        var authentication = new OAuth2AuthenticationToken(pending, pending.getAuthorities(), "google");
        var request = new MockHttpServletRequest();
        request.getSession().setAttribute(OAuth2AppLoginOriginFilter.SESSION_ATTR, true);
        var response = new MockHttpServletResponse();
        new OAuth2AuthenticationSuccessHandler(remember, tokens).onAuthenticationSuccess(request, response, authentication);
        assertThat(response.getRedirectedUrl()).isEqualTo("/players/oauth2/name");
        assertThat(request.getSession().getAttribute(OAuth2AppLoginOriginFilter.SESSION_ATTR)).isEqualTo(true);
        verifyNoInteractions(remember, tokens);
    }
}
