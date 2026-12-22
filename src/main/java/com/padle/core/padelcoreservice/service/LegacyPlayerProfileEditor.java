package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.application.identity.PlayerProfiles.ProfileUpdate;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class LegacyPlayerProfileEditor {
    private static final Set<String> LOCALES = Set.of("es", "ru", "en");

    private final PlayerProfiles profiles;
    private final PlayerService playerService;
    private final PlayerNamePolicy playerNames;

    public Result update(long playerId, Form form) {
        var player = profiles.findById(playerId).orElseThrow();
        boolean actualizado = false;
        String updatedName = player.nombre();
        String updatedLastName = player.apellido();
        String updatedEmail = player.email();
        String updatedPhone = player.telefono();
        String updatedLocale = player.preferredLocale();
        String updatedTelegram = player.telegramUsername();

        if (form.nombre() != null && !form.nombre().isEmpty() && !form.nombre().equals(player.nombre())) {
            updatedName = form.nombre();
            actualizado = true;
        }

        if (form.apellido() != null && !form.apellido().isEmpty() && !form.apellido().equals(player.apellido())) {
            updatedLastName = form.apellido();
            actualizado = true;
        }

        try {
            var checked = playerNames.change(player.nombre(), player.apellido(), updatedName, updatedLastName);
            updatedName = checked.firstName();
            updatedLastName = checked.lastName();
        } catch (PlayerNameException error) {
            return new Rejected(error.getMessage());
        }

        // Гостевой адрес @1padel.guest можно один раз заменить адресом игрока.
        if (form.email() != null && !form.email().equals(player.email())) {
            if (!player.isGuestAccount()) {
                return new Rejected("No puedes cambiar tu email");
            }

            String newEmail = form.email().trim();
            if (!newEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
                return new Rejected("Formato de email inválido");
            }
            if (playerService.existsByEmail(newEmail)) {
                return new Rejected("Este email ya está en uso por otro jugador");
            }

            updatedEmail = newEmail;
            actualizado = true;
            log.info("Email de invitado actualizado para jugador ID {}: nuevo email establecido", player.id());
        }

        if (form.telefono() != null && !form.telefono().equals(player.telefono())) {
            String newPhone = form.telefono().isBlank() ? null : form.telefono().trim();
            updatedPhone = newPhone;
            actualizado = true;
        }

        // Уровень игры обязателен и при редактировании профиля, не только при регистрации.
        // Форма не предлагает "Sin especificar" (fragments/nivel-options.html ::
        // options(selected, allowEmpty=false)), но сервер всё равно проверяет — на случай,
        // если запрос пришёл в обход формы.
        if (form.nivelJugador() == null || form.nivelJugador().isBlank()) {
            return new Rejected("El nivel de juego es obligatorio");
        }
        Nivel nivelParsed;
        try {
            nivelParsed = Nivel.fromValue(form.nivelJugador());
        } catch (IllegalArgumentException e) {
            return new Rejected("Nivel de juego inválido");
        }
        if (!Nivel.isPlayerLevel(nivelParsed)) {
            return new Rejected("Nivel de juego inválido");
        }
        if (nivelParsed != player.nivelJugador()) {
            actualizado = true;
        }

        if (form.preferredLocale() != null && !form.preferredLocale().isBlank()
                && LOCALES.contains(form.preferredLocale())
                && !form.preferredLocale().equals(player.preferredLocale())) {
            updatedLocale = form.preferredLocale();
            actualizado = true;
        }

        if (form.telegramUsername() != null && !form.telegramUsername().equals(player.telegramUsername())) {
            if (!form.telegramUsername().isBlank()) {
                String tg = form.telegramUsername().trim();
                // Добавляем @ если не указан
                if (!tg.startsWith("@")) {
                    tg = "@" + tg;
                }
                if (!tg.equals(player.telegramUsername())
                        && playerService.existsByTelegramUsername(tg)) {
                    return new Rejected("Este usuario de Telegram ya está en uso por otro jugador");
                }
                updatedTelegram = tg;
            } else {
                updatedTelegram = null;
            }
            actualizado = true;
        }

        if (form.newPassword() != null && !form.newPassword().isEmpty()) {
            if (form.currentPassword() == null || form.currentPassword().isEmpty()) {
                return new Rejected("Debes ingresar tu contraseña actual para cambiarla");
            }

            if (!playerService.checkPassword(player.id(), form.currentPassword())) {
                return new Rejected("La contraseña actual es incorrecta");
            }

            if (!form.newPassword().equals(form.confirmPassword())) {
                return new Rejected("Las contraseñas nuevas no coinciden");
            }

            playerService.cambiarPassword(player.id(), form.newPassword());
            actualizado = true;
            log.info("Contraseña actualizada para jugador ID {}", player.id());
        }

        if (!actualizado) {
            return new Unchanged();
        }
        playerService.actualizarJugador(player.id(), new ProfileUpdate(updatedName, updatedLastName,
                updatedEmail, updatedPhone, updatedTelegram, nivelParsed, updatedLocale));
        return new Updated(updatedEmail);
    }

    public record Form(String nombre, String apellido, String email, String telefono, String telegramUsername,
                       String nivelJugador, String preferredLocale, String currentPassword, String newPassword,
                       String confirmPassword) {}

    public sealed interface Result permits Updated, Unchanged, Rejected {}

    public record Updated(String email) implements Result {}

    public record Unchanged() implements Result {}

    public record Rejected(String message) implements Result {}
}
