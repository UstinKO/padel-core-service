package com.padle.core.web.player;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Controller
@RequestMapping("/recuperar-password")
public class PasswordResetController {
    private final PasswordResetActions actions;

    public PasswordResetController(PasswordResetActions actions) {
        this.actions = actions;
    }

    @PostMapping("/solicitar")
    @ResponseBody
    public Response solicitarReset(@Valid @RequestBody Request request) {
        if (actions.request(request.email())) {
            return new Response(true, "Si el email existe, recibirás instrucciones para recuperar tu contraseña");
        }
        return new Response(false, "Error al procesar la solicitud");
    }

    @GetMapping
    public String mostrarFormularioNuevoPassword(@RequestParam String token, @RequestParam(required = false) String destination) {
        if (!actions.validate(token)) {
            return "redirect:/login?error=reset_expired";
        }

        return "redirect:/?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)
                + actions.safeDestination(destination)
                        .map(value -> "&destination=" + URLEncoder.encode(value, StandardCharsets.UTF_8))
                        .orElse("");
    }

    @PostMapping("/confirmar")
    @ResponseBody
    public Response confirmarReset(@Valid @RequestBody Confirm confirm) {
        if (actions.confirm(confirm.token(), confirm.newPassword(), confirm.confirmPassword())) {
            return new Response(true, "Contraseña actualizada correctamente");
        }
        return new Response(false, "Error al actualizar la contraseña. El enlace puede haber expirado");
    }

    public record Request(
            @NotBlank(message = "El email es obligatorio") @Email(message = "Formato de email inválido") String email) {}

    public record Confirm(
            @NotBlank(message = "El token es obligatorio") String token,
            @NotBlank(message = "La nueva contraseña es obligatoria")
            @Size(min = 6, message = "La contraseña debe tener al menos 6 caracteres") String newPassword,
            @NotBlank(message = "La confirmación de contraseña es obligatoria") String confirmPassword) {}

    public record Response(boolean success, String message) {}
}
