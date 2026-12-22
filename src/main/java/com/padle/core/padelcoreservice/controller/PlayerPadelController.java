package com.padle.core.padelcoreservice.controller;

import com.padle.core.application.identity.PlayerNameException;

import com.padle.core.padelcoreservice.security.AccountDestination;
import com.padle.core.padelcoreservice.config.RecaptchaProperties;
import com.padle.core.padelcoreservice.exception.ContactValidationException;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.security.TournamentLogin;
import com.padle.core.padelcoreservice.security.PlayerUserService;
import com.padle.core.padelcoreservice.service.PlayerContactService;
import jakarta.validation.Validator;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import com.padle.core.padelcoreservice.exception.ClaimPhoneInUseException;
import com.padle.core.padelcoreservice.dto.PlayerPage;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.padelcoreservice.security.RateLimitFilter;
import com.padle.core.padelcoreservice.service.PlayerRegistrationService;
import com.padle.core.padelcoreservice.service.PlayerDirectoryService;
import com.padle.core.padelcoreservice.service.PlayerService;
import com.padle.core.padelcoreservice.service.RecaptchaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Controller
@RequestMapping("/players")
@RequiredArgsConstructor
public class PlayerPadelController {

    private final PlayerService playerService;
    private final PlayerDirectoryService playerDirectory;
    private final PlayerRegistrationService registration;
    private final PlayerUserService playerUsers;
    private final RecaptchaService recaptchaService;
    private final RecaptchaProperties recaptchaProperties;
    private final RateLimitFilter rateLimitFilter;
    private final MessageSource messages;
    private final Validator validator;

    @GetMapping("/registro")
    public String mostrarFormularioRegistro(Model model, HttpServletRequest request) {
        TournamentLogin.requestedTournament(request).ifPresent(id -> model.addAttribute(TournamentLogin.PARAMETER, id));
        return registrationForm(model);
    }

    private String registrationForm(Model model) {
        if (!model.containsAttribute("registroRequest")) {
            model.addAttribute("registroRequest", new RegistroRequestDto());
        }
        model.addAttribute("recaptchaSiteKey", recaptchaProperties.getSiteKey());
        model.addAttribute("recaptchaEnabled", recaptchaProperties.isEnabled());
        return "registro";
    }

    @PostMapping("/registro")
    public String registrarJugador(
            @ModelAttribute("registroRequest") RegistroRequestDto request,
            BindingResult result,
            @RequestParam(value = "g-recaptcha-response", required = false) String recaptchaToken,
            Model model,
            @RequestParam(value = "website", required = false) String honeypot,
            HttpServletRequest httpRequest) {

        TournamentLogin.requestedTournament(httpRequest).ifPresent(id -> model.addAttribute(TournamentLogin.PARAMETER, id));
        String ip = rateLimitFilter.extractIp(httpRequest);

        // HONEYPOT ПРОВЕРКА ПЕРВЫМ ДЕЛОМ
        if (honeypot != null && !honeypot.isBlank()) {
            log.warn("🪤 Honeypot triggered! IP: {}, honeypot value: '{}'", ip, honeypot);
            rateLimitFilter.markRegistrationFailed(ip);
            return "redirect:/?welcome=true";
        }

        // Проверяем reCAPTCHA
        if (!recaptchaService.verify(recaptchaToken)) {
            log.warn("reCAPTCHA fallida para IP: {}", ip);
            rateLimitFilter.markRegistrationFailed(ip);
            return registrationError(model, request, registrationMessage("registro.web.captcha"));
        }

        // Limpiar espacios
        if (request.getNombre() != null) request.setNombre(request.getNombre().trim());
        if (request.getApellido() != null) request.setApellido(request.getApellido().trim());
        if (request.getEmail() != null) request.setEmail(request.getEmail().trim());
        try {
            var contact = PlayerContactService.normalize(request.getTelefono(), request.getPhoneCountry(), request.getTelegramUsername());
            request.setTelefono(contact.telefono());
            request.setTelegramUsername(contact.telegramUsername().isEmpty() ? null : contact.telegramUsername());
        } catch (ContactValidationException e) {
            String key = e.code().equals("PHONE_REQUIRED") ? "registro.web.phone.required" : "contact.validation." + e.code();
            result.rejectValue(e.field(), key);
            return registrationError(model, request, registrationMessage(key));
        }
        if (request.getNivelJugador() == null || request.getNivelJugador() == Nivel.SIN_ESPECIFICAR) {
            result.rejectValue("nivelJugador", "registro.web.level.required");
        }
        new SpringValidatorAdapter(validator).validate(request, result);
        if (!request.passwordsMatch()) {
            result.rejectValue("confirmPassword", "registro.web.password.mismatch");
        }
        if (result.hasErrors()) {
            return registrationError(model, request, registrationMessage("registro.web.fields"));
        }

        // Определяем язык браузера и сохраняем в профиль
        request.setPreferredLocale(resolvePreferredLocale(httpRequest));

        try {
            // 1. Регистрируем игрока
            PlayerResponseDto jugadorRegistrado = registration.register(request);
            log.info("✅ Jugador registrado: {} (IP: {})", jugadorRegistrado.getEmail(), ip);

            // 2. Автоматический вход
            try {
                var player = playerUsers.loadUserByUsername(request.getEmail());

                UsernamePasswordAuthenticationToken authToken =
                        new UsernamePasswordAuthenticationToken(
                                player,
                                null,
                                player.getAuthorities()
                        );

                SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
                securityContext.setAuthentication(authToken);
                SecurityContextHolder.setContext(securityContext);

                HttpSession session = httpRequest.getSession(true);
                session.setAttribute(
                        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                        securityContext
                );

                log.info("✅ Usuario autenticado automáticamente: {}", request.getEmail());

            } catch (Exception e) {
                log.error("❌ No se pudo autenticar automáticamente: {}", e.getMessage());
            }

            var asado = AccountDestination.requested(httpRequest).filter(value -> AccountDestination.asadoPage(value) || AccountDestination.awardPage(value));
            if (asado.isPresent()) return "redirect:" + asado.orElseThrow();

            return "redirect:" + TournamentLogin.requestedTournament(httpRequest)
                    .map(TournamentLogin::registrationUrl).orElse("/?welcome=true");

        } catch (PlayerNameException e) {
            result.rejectValue(e.field(), e.code(), e.getMessage());
            return registrationError(model, request, e.getMessage());
        } catch (ClaimPhoneInUseException e) {
            e.whatsappUrl().ifPresent(url -> model.addAttribute("guestClaimWhatsappUrl", url));
            return registrationError(model, request, e.getMessage());
        } catch (IllegalArgumentException e) {
            log.info("Ошибка проверки регистрации для IP: {}", ip);

            return registrationError(model, request, e.getMessage());
        }
    }

    private String registrationError(Model model, RegistroRequestDto request, String message) {
        request.setPassword(null);
        request.setConfirmPassword(null);
        request.setRecaptchaToken(null);
        model.addAttribute("errorMessage", message);
        return registrationForm(model);
    }

    private String registrationMessage(String key) {
        return messages.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    private String resolvePreferredLocale(HttpServletRequest httpRequest) {
        Locale locale = httpRequest.getLocale();
        String lang = locale != null ? locale.getLanguage() : "es";
        return Set.of("es", "ru", "en").contains(lang) ? lang : "es";
    }

    @PostMapping("/api/registro")
    @ResponseBody
    public ResponseEntity<?> registrarJugadorApi(
            @Valid @RequestBody RegistroRequestDto request,
            HttpServletRequest httpRequest) {

        String ip = rateLimitFilter.extractIp(httpRequest);

        if (!recaptchaService.verify(request.getRecaptchaToken())) {
            log.warn("reCAPTCHA fallida (API) para IP: {}", ip);
            rateLimitFilter.markRegistrationFailed(ip);
            return ResponseEntity.badRequest()
                    .body("Verificación de seguridad fallida. Por favor intenta de nuevo.");
        }

        if (!request.passwordsMatch()) {
            return ResponseEntity.badRequest().body("Las contraseñas no coinciden");
        }

        try {
            PlayerResponseDto jugadorRegistrado = registration.register(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(jugadorRegistrado);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/api")
    @ResponseBody
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")
    public ResponseEntity<PlayerPage> obtenerTodosJugadoresApi(HttpServletRequest request) {
        var sort = Optional.ofNullable(request.getParameterValues("sort")).stream().flatMap(Arrays::stream)
                .map(item -> UriUtils.decode(item, StandardCharsets.UTF_8)).toList();
        return ResponseEntity.ok(playerDirectory.obtenerTodosJugadores(
                request.getParameter("page"), request.getParameter("size"), sort));
    }

    @GetMapping("/api/{id}")
    @ResponseBody
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")
    public ResponseEntity<?> obtenerJugadorPorIdApi(@PathVariable Long id) {
        try {
            PlayerResponseDto jugador = playerDirectory.obtenerJugadorPorId(id);
            return ResponseEntity.ok(jugador);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    @GetMapping("/api/confirmar-email")
    @ResponseBody
    public ResponseEntity<?> confirmarEmailApi(@RequestParam String codigo) {
        try {
            PlayerResponseDto jugador = playerService.confirmarEmail(codigo);
            return ResponseEntity.ok("Email confirmado exitosamente para: " + jugador.getEmail());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
