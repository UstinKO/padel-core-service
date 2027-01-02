package com.padle.core.padelcoreservice.security;

import com.padle.core.padelcoreservice.model.Owner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.InvalidCookieException;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices;

public class OwnerSafeRememberMeServices extends TokenBasedRememberMeServices {
    public OwnerSafeRememberMeServices(String key, UserDetailsService users) {
        super(key, users);
    }

    @Override
    public void onLoginSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        if (authentication.getPrincipal() instanceof Owner) {
            cancelCookie(request, response);
            return;
        }
        super.onLoginSuccess(request, response, authentication);
    }

    @Override
    protected UserDetails processAutoLoginCookie(String[] cookieTokens, HttpServletRequest request,
                                                HttpServletResponse response) {
        var user = super.processAutoLoginCookie(cookieTokens, request, response);
        if (user instanceof Owner) throw new InvalidCookieException("Администратору требуется обычный вход");
        return user;
    }
}
