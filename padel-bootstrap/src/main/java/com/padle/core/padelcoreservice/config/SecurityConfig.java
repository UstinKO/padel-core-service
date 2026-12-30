package com.padle.core.padelcoreservice.config;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.padelcoreservice.security.GuestSessionFilter;
import com.padle.core.padelcoreservice.security.AdminSessionFilter;
import com.padle.core.padelcoreservice.security.AdminSessionPolicy;
import org.springframework.beans.factory.ObjectProvider;
import com.padle.core.padelcoreservice.security.LegacyPlayerSessionFilter;
import com.padle.core.padelcoreservice.security.PlayerSessionAuthentication;

import com.padle.core.padelcoreservice.security.CustomAccessDeniedHandler;
import com.padle.core.padelcoreservice.security.AccountResponses;
import com.padle.core.padelcoreservice.security.AccountDestination;
import com.padle.core.padelcoreservice.dto.AccountDtos;
import com.padle.core.padelcoreservice.controller.api.SpaSessionController;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import com.padle.core.padelcoreservice.security.JwtAuthenticationFilter;
import com.padle.core.padelcoreservice.security.RateLimitFilter;
import com.padle.core.padelcoreservice.security.TournamentLogin;
import com.padle.core.padelcoreservice.security.oauth2.CustomOAuth2UserService;
import com.padle.core.padelcoreservice.security.oauth2.PendingPlayerNameFilter;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2AppLoginOriginFilter;
import com.padle.core.padelcoreservice.security.oauth2.TournamentOAuth2AuthorizationRequestRepository;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2AuthenticationSuccessHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Optional;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
@Import(SecurityBeansConfig.class)
public class SecurityConfig {
    private final ObjectProvider<AdminSessionPolicy> adminSessionPolicies;
    private final MetaBrowserSettings metaSettings;
    private final AccountResponses accountResponses;
    private final SpaSessionController sessions;
    private final Environment environment;

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomOAuth2UserService customOAuth2UserService;
    private final PlayerProfiles players;
    private final OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> authorizationCodeTokenResponseClient;
    private final OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;
    private final RateLimitFilter rateLimitFilter;
    private final CustomAccessDeniedHandler customAccessDeniedHandler;
    private final RememberMeServices rememberMeServices;
    private final OAuth2AppLoginOriginFilter oAuth2AppLoginOriginFilter;

    private static boolean isGuestClaimPath(String path) {
        return path.equals("/api/players/me/guest-profile-claims")
                || path.equals("/api/admin/guest-profile-claims")
                || path.startsWith("/api/admin/guest-profile-claims/")
                || (path.startsWith("/api/admin/players/") && path.endsWith("/activate-guest-profile"));
    }

    private static final Pattern PREVIEW_EVENT = Pattern.compile("/preview/torneo/[1-9][0-9]{0,18}");

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, PlayerSessionAuthentication playerSessions)
            throws Exception {
        return http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        // Дефолтный XorCsrfTokenRequestAttributeHandler маскирует токен (BREACH-защита)
                        // для форм, рендерящих ${_csrf.token} на сервере. Но JS в csrf.js читает "сырое"
                        // значение напрямую из cookie XSRF-TOKEN и шлёт его как есть в заголовке — с Xor-
                        // обработчиком такое сравнение не пройдёт (сервер ждёт маскированное значение).
                        // Используем немаскирующий обработчик — стандартная рекомендация Spring Security
                        // для cookie-based CSRF, читаемого через JS.
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        // Bearer JWT (заголовок Authorization) не подвержен CSRF — его нельзя
                        // выставить форгед cross-site запросом, в отличие от session-cookie.
                        // Игнорируем такие запросы, чтобы не ломать stateless API-клиентов.
                        .ignoringRequestMatchers(request -> hasBearerAuthorization(request.getHeader("Authorization"))
                                && !isGuestClaimPath(request.getRequestURI().substring(request.getContextPath().length())))
                        // SockJS-фоллбэк транспорты (xhr/xhr_streaming — для клиентов без
                        // нативного WebSocket) шлют служебные POST без X-XSRF-TOKEN — это не fetch,
                        // csrf.js их не видит. Канал только для broadcast сервер→клиент (нет ни одного
                        // @MessageMapping), все мутации идут через отдельные CSRF-защищённые /api/**.
                        .ignoringRequestMatchers("/api/auth/login", "/api/auth/refresh", "/ws/**",
                                "/api/league/telegram/session", "/api/league/telegram/days",
                                "/api/league/telegram/days/photo",
                                "/api/league/telegram/games/*/review", "/api/league/telegram/games/*/void")
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(request -> PreviewPagePolicy.allowsPublicRead(request, environment))
                        .permitAll()
                        .requestMatchers(request -> environment.acceptsProfiles(Profiles.of("preview"))
                                && (request.getMethod().equals("GET") || request.getMethod().equals("HEAD"))
                                && (request.getServletPath().equals("/preview/players/dashboard")
                                || request.getServletPath().equals("/preview/players/events")
                                || request.getServletPath().equals("/preview/perfil")
                                || PREVIEW_EVENT.matcher(request.getServletPath()).matches()))
                        .hasAnyRole("PLAYER", "SUPER_ADMIN")
                        .requestMatchers("/preview", "/preview/**").hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/tournaments/team-playoff/*/tv").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/tournaments/team-playoff/*/tv").permitAll()
                        .requestMatchers(
                                "/",
                                "/index",
                                "/partners", "/partners/",
                                "/partners/index.html", "/partners/en/index.html", "/partners/ru/index.html",
                                "/partners/styles.css", "/partners/media/*.webp",
                                "/torneos",
                                "/torneo/**",
                                "/clubs",
                                "/clubs/**",
                                "/ranking",
                                "/tournaments/americano/*",
                                "/tournaments/americano/*/ranking",
                                "/tournaments/team-americano/*",
                                "/tournaments/team-americano/*/ranking",
                                "/tournaments/team-playoff/*",
                                "/tournaments/king-of-court/*",
                                "/waitlist/**",
                                "/login",
                                "/telegram/connect",
                                "/telegram/connect/context",
                                "/telegram/join",
                                "/players/registro",
                                "/players/registro/**",
                                "/players/confirmar-email",
                                "/api/auth/**",
                                "/api/players/registro",
                                "/api/password-reset/**",
                                "/api/players/confirmar-email/**",
                                "/terminos",
                                "/privacidad",
                                "/cookies",
                                "/legal/**",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/webjars/**",
                                "/web/**",
                                "/css/**",
                                "/js/**",
                                "/images/**",
                                // Анонимно — только health (readiness деплоя) и prometheus (скрейп изнутри
                                // Docker-сети); снаружи Nginx отдаёт из /actuator только health
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/prometheus",
                                "/favicon.ico",
                                "/players/confirmar-email",
                                "/players/confirmar-email/**",
                                "/error",
                                "/error/rate-limit",
                                "/error/403",
                                "/recuperar-password/solicitar",
                                "/recuperar-password/confirmar",
                                "/recuperar-password",
                                "/recuperar-password/**",
                                "/oauth2/**",
                                "/login/oauth2/**",
                                "/double-registration/complete",
                                "/double-registration/accept-pair",
                                // Self-service действия из email для резервной заявки без
                                // партнёра — токен-based, без логина (как /waitlist/confirm выше).
                                "/reserva/accion/**",
                                "/ws/**",
                                "/api/cookies/**",
                                "/api/marketing/**",
                                // Короткие маркетинговые ссылки календаря турниров
                                "/oct-tg",
                                "/oct-wa",
                                "/oct-ig",
                                // Короткая ссылка для профиля Instagram
                                "/ig-bio",
                                "/ig-story",
                                "/ig-ru",
                                "/tg-calendar",
                                "/tg-posts",
                                "/wa-info",
                                "/wa-broadcast",
                                "/threads",
                                "/qr/reby/site",
                                "/qr/reby/telegram",
                                // Веб-версия клиента 1Padel.App — статика; приватные данные
                                // клиент берёт из /api/** по Bearer-токену, их авторизация не меняется
                                "/app",
                                "/app/**"
                        ).permitAll()
                        // Только GET-оболочка: контроллер перенаправляет анонимного посетителя
                        // на вход с каноническим destination; данные остаются в защищённом API.
                        .requestMatchers(HttpMethod.GET, "/community/asado", "/community/awards/2026").permitAll()
                        .requestMatchers("/players/dashboard", "/legacy/players/dashboard").authenticated()
                        .requestMatchers("/players/lista").authenticated()
                        .requestMatchers("/players/perfil/**").authenticated()
                        .requestMatchers("/players/mis-torneos").authenticated()
                        .requestMatchers("/admin/marketing/qr", "/admin/marketing/registration-sources",
                                "/admin/rating-feedback", "/admin/rating-feedback/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/admin/**").hasAnyRole("OWNER", "SUPER_ADMIN", "ORGANIZER", "ADMIN", "CLUB_ADMIN")
                        // Внутренний тестовый инструментарий организатора (JDBC-based, см. PROJECT.md) —
                        // доступен только владельцу платформы, не ORGANIZER/ADMIN.
                        .requestMatchers("/test/tournaments/**").hasRole("SUPER_ADMIN")
                        // Ручная проверка Telegram-интеграции шлёт сообщения в рабочую группу
                        // и напоминания игрокам — только SUPER_ADMIN, под CSRF, как любая мутация.
                        .requestMatchers("/test/telegram/**").hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.HEAD,
                                "/api/public/events/*/live", "/api/public/events/*/playoff-opponents",
                                "/api/public/events/*/television",
                                "/api/public/king-of-court/*/live").permitAll()
                        // Публичные GET-эндпоинты King of Court для страницы зрителей
                        .requestMatchers(HttpMethod.GET,
                                "/api/king-of-court/tournaments/*/state",
                                "/api/king-of-court/tournaments/*/ranking",
                                "/api/king-of-court/tournaments/*/players/*/history",
                                "/api/king-of-court/ping",
                                "/api/tournaments/double/*/looking-for-partner",
                                "/api/tournaments/*/booking-prices",
                                "/api/internal/telegram-pipeline/status",
                                // Публичное расписание для мобильного приложения —
                                // анонимное чтение, те же правила видимости, что у /torneo/{id}.
                                "/api/public/config", "/api/public/player-name-policy", "/api/public/events/*", "/api/public/calendar", "/api/public/calendar/catalog",
                                "/api/public/events/*/live", "/api/public/events/*/playoff-opponents",
                                "/api/public/events/*/television",
                                "/api/public/king-of-court/*/live", "/api/public/home", "/api/public/catalog", "/api/public/clubs", "/api/public/clubs/*",
                                "/api/public/tournaments",
                                "/api/public/tournaments/*",
                                "/api/public/tournaments/*/calendar",
                                "/api/public/tournaments/*/calendar/google",
                                "/api/public/tournaments/*/calendar/event.ics",
                                "/participacion/*"
                        ).permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST,
                                "/api/tournaments/double/accept-pair",
                                "/api/tournaments/double/decline-pair"
                        ).permitAll()
                        .requestMatchers("/api/admin/marketing/qr-stats", "/api/admin/marketing/qr-summary", "/api/admin/marketing/registration-sources").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/admin/events/calendar", "/api/admin/organizers/**").hasAnyRole("OWNER", "SUPER_ADMIN", "ORGANIZER", "ADMIN", "CLUB_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/league/telegram", "/api/league/telegram").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/league/telegram/session", "/api/league/telegram/days",
                                "/api/league/telegram/days/photo",
                                "/api/league/telegram/games/*/review", "/api/league/telegram/games/*/void").permitAll()
                        .requestMatchers("/api/league/scorekeepers", "/api/league/scorekeepers/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .accessDeniedHandler(customAccessDeniedHandler)
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (request.getRequestURI().startsWith("/api/") || AccountResponses.wantsJson(request)) {
                                accountResponses.error(request, response, HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
                            } else {
                                var management = "GET".equals(request.getMethod())
                                        ? (adminSessionPolicies.getIfAvailable() == null
                                            ? AccountDestination.tournamentManagement(request.getRequestURI())
                                            : AccountDestination.sessionManagementPage(request.getRequestURI()))
                                        : Optional.<String>empty();
                                if (management.isPresent()) {
                                    var expired = request.getRequestedSessionId() != null
                                            && !request.isRequestedSessionIdValid() ? "expired=true&" : "";
                                    response.sendRedirect("/login?" + expired + "destination="
                                            + URLEncoder.encode(management.orElseThrow(), StandardCharsets.UTF_8));
                                } else {
                                    new LoginUrlAuthenticationEntryPoint("/login").commence(request, response, exception);
                                }
                            }
                        })
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                )
                .addFilterBefore(new AdminSessionFilter(adminSessionPolicies, accountResponses), CsrfFilter.class)
                .addFilterAfter(new LegacyPlayerSessionFilter(playerSessions), SecurityContextHolderFilter.class)
                .addFilterBefore(new PendingPlayerNameFilter(), org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                // Должен успеть записать в сессию признак "вход из 1Padel.App"
                // до того, как Spring Security перенаправит на Google.
                .addFilterBefore(oAuth2AppLoginOriginFilter, OAuth2AuthorizationRequestRedirectFilter.class)
                // Spring Security 6 генерирует CSRF-токен лениво: cookie XSRF-TOKEN пишется,
                // только если токен реально прочитан за время запроса (обычно — рендером
                // th:action формы). Страницы без форм (чисто JS/fetch) иначе останутся без
                // cookie. Форсируем чтение токена на каждом запросе.
                .addFilterAfter(csrfCookieFilter(), CsrfFilter.class)
                .addFilterBefore(new GuestSessionFilter(players), org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                .oauth2Login(oauth2 -> oauth2
                        .loginPage("/login")
                        .tokenEndpoint(token -> token
                                .accessTokenResponseClient(authorizationCodeTokenResponseClient)
                        )
                        .userInfoEndpoint(userInfo -> userInfo
                                .userService(customOAuth2UserService)
                        )
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestRepository(new TournamentOAuth2AuthorizationRequestRepository()))
                        .successHandler(oAuth2AuthenticationSuccessHandler)
                        .failureHandler((request, response, exception) -> response.sendRedirect(
                                TournamentLogin.failureUrl("oauth2", TournamentLogin.authorizedTournament(request))
                                + AccountDestination.authorized(request).map(value -> "&destination=" + URLEncoder.encode(value, StandardCharsets.UTF_8)).orElse("")))
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .usernameParameter("username")
                        .passwordParameter("password")
                        .successHandler(customAuthenticationSuccessHandler())
                        .failureHandler(customAuthenticationFailureHandler())
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler((request, response, authentication) -> {
                            if (AccountResponses.wantsJson(request)) {
                                accountResponses.json(response, 200, new AccountDtos.Result(true, "LOGGED_OUT", "/"));
                            } else response.sendRedirect("/");
                        })
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .clearAuthentication(true)
                        .permitAll()
                )
                // Общий бин RememberMeServices (SecurityBeansConfig) — тот же экземпляр
                // явно вызывает OAuth2AuthenticationSuccessHandler после Google-логина,
                // поэтому remember-me кука одинаково валидна что после формы,
                // что после OAuth2.
                .rememberMe(remember -> remember.rememberMeServices(rememberMeServices))
                .headers(headers -> headers
                        // Только Telegram Web может встроить отдельную страницу Mini App.
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::disable)
                        .contentTypeOptions(content -> {})
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31536000))
                        .addHeaderWriter((request, response) -> {
                            boolean leagueMiniApp = request.getRequestURI().equals(request.getContextPath() + "/league/telegram");
                            String telegramScript = leagueMiniApp ? " https://telegram.org" : "";
                            String ancestors = leagueMiniApp ? "https://web.telegram.org" : "'none'";
                            if (!leagueMiniApp) response.setHeader("X-Frame-Options", "DENY");
                            response.setHeader("Content-Security-Policy", "default-src 'self'; "
                                    + "script-src 'self' 'unsafe-inline' https://cdnjs.cloudflare.com https://fonts.googleapis.com "
                                    + "https://www.google.com https://www.gstatic.com https://cdn.jsdelivr.net "
                                    + "https://www.googletagmanager.com https://www.clarity.ms https://scripts.clarity.ms"
                                    + telegramScript + (metaSettings.browserEnabled() ? " https://connect.facebook.net; " : "; ")
                                    + "style-src 'self' 'unsafe-inline' https://cdnjs.cloudflare.com https://fonts.googleapis.com https://cdn.jsdelivr.net; "
                                    + "font-src 'self' https://fonts.gstatic.com https://cdnjs.cloudflare.com https://cdn.jsdelivr.net; "
                                    + "img-src 'self' data: https:; "
                                    + "connect-src 'self' https://www.google.com https://www.googletagmanager.com "
                                    + "https://www.google-analytics.com https://*.google-analytics.com https://*.clarity.ms"
                                    + (metaSettings.browserEnabled() ? " https://www.facebook.com https://connect.facebook.net; " : "; ")
                                    + "frame-src https://www.google.com; frame-ancestors " + ancestors + ";");
                        })
                )
                .build();
    }

    private static boolean hasBearerAuthorization(String authorization) {
        return authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7);
    }

    @Bean
    public OncePerRequestFilter csrfCookieFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                             HttpServletResponse response,
                                             FilterChain filterChain)
                    throws ServletException, IOException {
                CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
                if (csrfToken != null) {
                    csrfToken.getToken();
                }
                filterChain.doFilter(request, response);
            }
        };
    }

    @Bean
    public AuthenticationFailureHandler customAuthenticationFailureHandler() {
        return (request, response, exception) -> {
            log.info("Отказ при входе: {}", exception.getClass().getSimpleName());
            if (AccountResponses.wantsJson(request)) {
                accountResponses.error(request, response, HttpStatus.UNAUTHORIZED, "LOGIN_INVALID");
                return;
            }

            boolean notConfirmed = exception instanceof DisabledException
                    || exception instanceof org.springframework.security.authentication.LockedException;
            var destination = AccountDestination.requested(request).filter(value -> AccountDestination.telegramConnect(value) || AccountDestination.asadoPage(value) || AccountDestination.awardPage(value)
                    || AccountDestination.sessionManagementPage(value).isPresent());
            response.sendRedirect(TournamentLogin.failureUrl(
                    notConfirmed ? "not_confirmed" : "true", TournamentLogin.requestedTournament(request))
                    + destination.map(value -> "&destination=" + URLEncoder.encode(value, StandardCharsets.UTF_8))
                            .orElse(""));
        };
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(
                "http://localhost:8080", "http://localhost:8081", "http://localhost:3000",
                "https://epadel.org", "https://www.epadel.org",
                "https://1-padel.com", "https://www.1-padel.com"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Authorization"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public AuthenticationSuccessHandler customAuthenticationSuccessHandler() {
        return (request, response, authentication) -> {
            adminSessionPolicies.ifAvailable(policy -> policy.begin(request, authentication));
            String targetUrl = "/players/dashboard";

            boolean isAdmin = authentication.getAuthorities().stream()
                    .anyMatch(auth -> auth.getAuthority().equals("ROLE_OWNER") ||
                            auth.getAuthority().equals("ROLE_SUPER_ADMIN") ||
                            auth.getAuthority().equals("ROLE_ORGANIZER") ||
                            auth.getAuthority().equals("ROLE_ADMIN") ||
                            auth.getAuthority().equals("ROLE_CLUB_ADMIN"));

            if (isAdmin) {
                targetUrl = "/admin";
            } else {
                targetUrl = TournamentLogin.requestedTournament(request)
                        .map(TournamentLogin::registrationUrl)
                        .orElse(targetUrl);
            }

            targetUrl = AccountDestination.requested(request).orElse(targetUrl);
            if (AccountResponses.wantsJson(request)) {
                accountResponses.json(response, 200, new AccountDtos.Login(true, sessions.sessionResponse(authentication), targetUrl));
            } else response.sendRedirect(targetUrl);
        };
    }
}
