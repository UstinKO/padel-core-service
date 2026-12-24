package com.padle.core.padelcoreservice.security;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminSessionPolicyTest {
    private static final Instant START = Instant.parse("2026-11-29T12:00:00Z");
    private final OwnerAccounts owners = mock(OwnerAccounts.class);
    private final Owner owner = Owner.builder().id(7L).email("admin@example.test").password("hash")
            .clubId(1L).clubIds(Set.of(1L)).build();
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @ParameterizedTest
    @EnumSource(OwnerAccount.Role.class)
    void fixedDeadlineSurvivesIdleAndNewPolicyInstanceButNeverSlides(OwnerAccount.Role role) {
        owner.setRole(OwnerRole.valueOf(role.name()));
        when(owners.findForLogin(owner.getUsername())).thenReturn(Optional.of(login(role, "hash", true, Set.of(1L))));
        at(START).begin(request, UsernamePasswordAuthenticationToken.authenticated(owner, null, owner.getAuthorities()));
        var session = request.getSession();
        var grant = (AdminSessionPolicy.Grant) session.getAttribute(AdminSessionPolicy.GRANT);
        assertThat(session.getMaxInactiveInterval()).isEqualTo(43200);
        assertThat(grant.expiresAt()).isEqualTo(START.plusSeconds(43200));
        assertThat(at(START.plusSeconds(3600)).valid(session, owner)).isTrue();
        assertThat(at(START.plusSeconds(8 * 3600)).valid(session, owner)).isTrue();
        assertThat(at(START.plusSeconds(43199)).valid(session, owner)).isTrue();
        assertThat(session.getAttribute(AdminSessionPolicy.GRANT)).isEqualTo(grant);
        assertThat(at(START.plusSeconds(43200)).valid(session, owner)).isFalse();
        assertThat(at(START.plusSeconds(43201)).valid(session, owner)).isFalse();
    }

    @Test
    void passwordRoleAssignmentsAndBlockRevokeGrant() {
        when(owners.findForLogin(owner.getUsername())).thenReturn(Optional.of(login(OwnerAccount.Role.ORGANIZER, "hash", true, Set.of(1L))));
        var policy = at(START);
        policy.begin(request, UsernamePasswordAuthenticationToken.authenticated(owner, null, owner.getAuthorities()));
        var session = request.getSession();
        for (var changed : new OwnerAccounts.Login[]{
                login(OwnerAccount.Role.ORGANIZER, "new-password-hash", true, Set.of(1L)),
                login(OwnerAccount.Role.ADMIN, "hash", true, Set.of(1L)),
                login(OwnerAccount.Role.ORGANIZER, "hash", true, Set.of(2L)),
                login(OwnerAccount.Role.ORGANIZER, "hash", false, Set.of(1L))}) {
            when(owners.findForLogin(owner.getUsername())).thenReturn(Optional.of(changed));
            assertThat(policy.valid(session, owner)).isFalse();
        }
        when(owners.findForLogin(owner.getUsername())).thenReturn(Optional.empty());
        assertThat(policy.valid(session, owner)).isFalse();
    }

    @Test
    void legacyOrDifferentOwnerSessionCannotAcquireFreshTwelveHours() {
        assertThat(at(START).valid(request.getSession(), owner)).isFalse();
        request.getSession().setAttribute(AdminSessionPolicy.GRANT,
                new AdminSessionPolicy.Grant(9L, START.plusSeconds(43200), "fingerprint"));
        assertThat(at(START).valid(request.getSession(), owner)).isFalse();
    }

    @Test
    void accountChangedBetweenPasswordCheckAndSuccessHandlerDoesNotKeepOldRights() {
        when(owners.findForLogin(owner.getUsername()))
                .thenReturn(Optional.of(login(OwnerAccount.Role.ADMIN, "new-hash", true, Set.of(1L))));
        var policy = at(START);
        policy.begin(request, UsernamePasswordAuthenticationToken.authenticated(owner, null, owner.getAuthorities()));
        assertThat(policy.valid(request.getSession(), owner)).isFalse();
    }

    private AdminSessionPolicy at(Instant instant) {
        return new AdminSessionPolicy(owners, Clock.fixed(instant, ZoneOffset.UTC));
    }

    private OwnerAccounts.Login login(OwnerAccount.Role role, String hash, boolean active, Set<Long> clubs) {
        return new OwnerAccounts.Login(new OwnerAccount(7L, owner.getEmail(), "QA", "Admin", null,
                null, role, 1L, clubs, null, null, null, active), hash);
    }
}
