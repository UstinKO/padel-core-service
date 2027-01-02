package com.padle.core.padelcoreservice.security;

import com.padle.core.padelcoreservice.model.Owner;
import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminSessionFilterTest {
    private final AdminSessionPolicy policy = mock(AdminSessionPolicy.class);
    private final ObjectProvider<AdminSessionPolicy> policies = mock(ObjectProvider.class);
    private final AccountResponses responses = mock(AccountResponses.class);
    private final Owner owner = Owner.builder().id(7L).email("qa-filter@example.test").build();

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void expiredMutationReturnsUnauthorizedWithoutReachingApplication() throws Exception {
        var request = authenticated("POST", "/tournaments/team-playoff/api/matches/1/result");
        var response = new MockHttpServletResponse();
        doAnswer(invocation -> { response.setStatus(401); return null; })
                .when(responses).error(eq(request), eq(response), eq(HttpStatus.UNAUTHORIZED), eq("SESSION_REQUIRED"));
        var mutated = new AtomicBoolean();
        filter().doFilter(request, response, (req, res) -> mutated.set(true));
        assertThat(mutated).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void expiredGetReturnsToOriginalPaymentsPageAfterLogin() throws Exception {
        var request = authenticated("GET", "/admin/tournaments/42/payments");
        var response = new MockHttpServletResponse();
        filter().doFilter(request, response, mock(FilterChain.class));
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?expired=true&destination=%2Fadmin%2Ftournaments%2F42%2Fpayments");
    }

    @Test
    void accountStorageFailureNeverFallsBackToUnverifiedPermissions() {
        var request = authenticated("POST", "/api/tournaments/42");
        when(policy.valid(any(), eq(owner))).thenThrow(new DataAccessResourceFailureException("qa-only-failure"));
        var mutated = new AtomicBoolean();
        assertThatThrownBy(() -> filter().doFilter(request, new MockHttpServletResponse(), (req, res) -> mutated.set(true)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(mutated).isFalse();
    }

    private MockHttpServletRequest authenticated(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        request.getSession();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(owner, null, owner.getAuthorities()));
        return request;
    }

    private AdminSessionFilter filter() {
        when(policies.getIfAvailable()).thenReturn(policy);
        return new AdminSessionFilter(policies, responses);
    }
}
