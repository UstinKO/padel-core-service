package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.padelcoreservice.mapper.PlayerPrincipalMapper;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2AuthenticationSuccessHandler;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2PlayerPrincipal;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2UserManagementService;
import com.padle.core.padelcoreservice.security.oauth2.PendingPlayerName;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@Controller
public class OAuthPlayerNameController {
    private final OAuth2UserManagementService users;
    private final OAuth2AuthenticationSuccessHandler success;

    public OAuthPlayerNameController(OAuth2UserManagementService users,
                                    @Qualifier("oAuth2AuthenticationSuccessHandler") OAuth2AuthenticationSuccessHandler success) {
        this.users = users;
        this.success = success;
    }

    @GetMapping("/players/oauth2/name")
    public String form(Authentication authentication, Model model, HttpServletResponse response) {
        var pending = pending(authentication);
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("nameForm", new NameForm(pending.firstName(), pending.lastName()));
        return "players/oauth2-name";
    }

    @GetMapping("/api/oauth2/name")
    @ResponseBody
    public NameForm pendingName(Authentication authentication, HttpServletResponse response) {
        var pending = pending(authentication);
        response.setHeader("Cache-Control", "no-store");
        return new NameForm(pending.firstName(), pending.lastName());
    }

    @PostMapping("/api/oauth2/name")
    @ResponseBody
    public void completeJson(@Valid @RequestBody NameForm form, Authentication authentication,
                             HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        finish(pending(authentication), form, request, response);
    }

    @PostMapping("/players/oauth2/name")
    public String complete(@Valid @ModelAttribute("nameForm") NameForm form, BindingResult errors,
                           Authentication authentication, HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        var pending = pending(authentication);
        response.setHeader("Cache-Control", "no-store");
        if (errors.hasErrors()) {
            return "players/oauth2-name";
        }
        try {
            finish(pending, form, request, response);
            return null; // Ответ и переход завершает штатный обработчик OAuth.
        } catch (PlayerNameException error) {
            errors.rejectValue(error.field(), error.code(), error.getMessage());
            return "players/oauth2-name";
        }
    }

    private void finish(PendingPlayerName pending, NameForm form, HttpServletRequest request,
                        HttpServletResponse response) throws ServletException, IOException {
        var login = users.createOrUpdateUser(pending.email(), form.nombre().strip(), form.apellido().strip(), pending.provider());
        var principal = new OAuth2PlayerPrincipal(pending, PlayerPrincipalMapper.INSTANCE.toPrincipal(login));
        var authenticated = new OAuth2AuthenticationToken(principal, principal.getAuthorities(), pending.provider());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticated);
        SecurityContextHolder.setContext(context);
        request.getSession(true);
        request.changeSessionId();
        new HttpSessionSecurityContextRepository().saveContext(context, request, response);
        success.onAuthenticationSuccess(request, response, authenticated);
    }

    private PendingPlayerName pending(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof PendingPlayerName pending)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (pending.expired()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return pending;
    }

    public record NameForm(@NotBlank @Size(max = 100) String nombre,
                           @NotBlank @Size(max = 100) String apellido) {}
}
