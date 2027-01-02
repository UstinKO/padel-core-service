package com.padle.core.padelcoreservice.security;

import com.padle.core.padelcoreservice.model.Owner;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices;

import static org.assertj.core.api.Assertions.assertThat;

class OwnerSafeRememberMeServicesTest {
    @Test
    void oldSignedOwnerCookieCannotRestoreAdministratorButPlayersKeepExistingFlow() {
        var owner = Owner.builder().id(7L).email("qa-owner@example.test").password("qa-hash").build();
        var player = User.withUsername("qa-player@example.test").password("qa-hash").roles("PLAYER").build();
        UserDetailsService users = name -> name.equals(owner.getUsername()) ? owner : player;
        var legacy = new TokenBasedRememberMeServices("qa-only-key", users);
        var current = new OwnerSafeRememberMeServices("qa-only-key", users);
        for (var user : new UserDetails[]{owner, player}) {
            var request = new MockHttpServletRequest();
            var response = new MockHttpServletResponse();
            legacy.onLoginSuccess(request, response,
                    UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
            request.setCookies(response.getCookie("remember-me"));
            var restored = current.autoLogin(request, new MockHttpServletResponse());
            if (user == owner) assertThat(restored).isNull();
            else assertThat(restored).isNotNull();
        }
    }
}
