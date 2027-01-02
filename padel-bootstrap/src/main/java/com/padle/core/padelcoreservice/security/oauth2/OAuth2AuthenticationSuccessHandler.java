package com.padle.core.padelcoreservice.security.oauth2;

import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.security.JwtService;
import com.padle.core.padelcoreservice.security.AccountDestination;
import com.padle.core.padelcoreservice.security.TournamentLogin;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.rememberme.AbstractRememberMeServices;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2AuthenticationSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final RememberMeServices rememberMeServices;
    private final JwtService jwtService;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {

        if (authentication.getPrincipal() instanceof PendingPlayerName) {
            response.setHeader("Cache-Control", "no-store");
            getRedirectStrategy().sendRedirect(request, response, "/players/oauth2/name");
            return;
        }

        PlayerPrincipal player = (OAuth2PlayerPrincipal) authentication.getPrincipal();

        log.info("OAuth2 login exitoso para: {} (ID: {})", player.getEmail(), player.getId());

        // Устанавливаем аутентификацию в SecurityContext (важно!)
        SecurityContextHolder.getContext().setAuthentication(authentication);

        // У кнопки "Войти через Google" нет и не может быть чекбокса "запомнить меня" — логин
        // завершается редиректом от самого Google, не нашей формой, поэтому параметра
        // remember-me, который проверяет AbstractRememberMeServices.rememberMeRequested(),
        // взять неоткуда. Считаем "Войти через Google" неявным "запомнить меня" — подставляем
        // параметр сами через обёртку запроса, иначе remember-me cookie для OAuth2-логина
        // не выставлялась бы и сессия не переживала закрытие браузера.
        HttpServletRequest requestWithRememberMe = new HttpServletRequestWrapper(request) {
            @Override
            public String getParameter(String name) {
                if (AbstractRememberMeServices.DEFAULT_PARAMETER.equals(name)) {
                    return "true";
                }
                return super.getParameter(name);
            }
        };
        rememberMeServices.loginSuccess(requestWithRememberMe, response, authentication);

        // Вход, инициированный клиентом 1Padel.App (OAuth2AppLoginOriginFilter
        // проставил флаг в сессию ещё до редиректа на Google) — возвращаем в приложение с
        // токенами во fragment URL (не в query/path — fragment не уходит на сервер и не
        // попадает в Referer/access-логи), а не на /players/dashboard.
        HttpSession session = request.getSession(false);
        var tournament = TournamentLogin.authorizedTournament(request);
        if (tournament.isPresent()) {
            if (session != null) {
                session.removeAttribute(OAuth2AppLoginOriginFilter.SESSION_ATTR);
            }
            getRedirectStrategy().sendRedirect(request, response, TournamentLogin.registrationUrl(tournament.get()));
            return;
        }

        if (session != null && session.getAttribute(OAuth2AppLoginOriginFilter.SESSION_ATTR) != null) {
            session.removeAttribute(OAuth2AppLoginOriginFilter.SESSION_ATTR);

            String accessToken = jwtService.generateToken(player, player.getId(), player.getNombreCompleto());
            String refreshToken = jwtService.generateRefreshToken(player, player.getId());

            String redirectUrl = "/app/#accessToken=" + urlEncode(accessToken)
                    + "&refreshToken=" + urlEncode(refreshToken)
                    + "&expiresIn=" + jwtService.getAccessTokenExpirationMs();
            getRedirectStrategy().sendRedirect(request, response, redirectUrl);
            return;
        }

        getRedirectStrategy().sendRedirect(request, response,
                AccountDestination.authorized(request).orElse("/players/dashboard"));
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
