package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerClaimPhone;
import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfileManagement;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.SoloRoster.PlayerInput;
import com.padle.core.application.registration.SoloRosterException;
import com.padle.core.application.tournament.Nivel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class SoloRosterPlayers {
    private final PlayerProfiles profiles;
    private final PlayerContacts contacts;
    private final PlayerDirectory directory;
    private final PlayerProfileManagement service;

    public List<Profile> search(String query) {
        if (query.strip().matches("#[0-9]{1,18}")) {
            return profiles.findById(Long.parseLong(query.strip().substring(1))).filter(Profile::activo).stream().toList();
        }
        return directory.rosterCandidates(query.strip(), query.replaceAll("\\D", ""), telegram(query));
    }

    public void lock(PlayerInput input) {
        if (input == null || input.id() != null) return;
        var keys = new ArrayList<String>();
        if (!blank(input.phone())) {
            contacts.claimPhoneKey(input.phone()).ifPresent(key -> keys.add(PlayerClaimPhone.LOCK_PREFIX + key));
            keys.add(PlayerClaimPhone.LOCK_PREFIX + input.phone().replaceAll("\\D", ""));
        }
        String username = telegram(input.telegram());
        if (!username.isBlank()) keys.add("roster-telegram:" + username.toLowerCase(Locale.ROOT));
        keys.stream().distinct().sorted().forEach(contacts::acquireContactLock);
    }

    public Profile resolve(PlayerInput input) {
        if (input == null) throw new SoloRosterException("solo.error.player");
        if (input.id() != null) {
            return profiles.findById(input.id()).filter(Profile::activo)
                    .orElseThrow(() -> new SoloRosterException("solo.error.player"));
        }

        if (blank(input.firstName()) || blank(input.lastName()) || blank(input.phone())
                || !input.phone().replaceAll("\\D", "").matches("[0-9]{7,15}")) {
            throw new SoloRosterException("solo.error.guest");
        }
        String username = telegram(input.telegram());
        if (!username.isBlank() && !username.matches("[A-Za-z][A-Za-z0-9_]{4,31}")) {
            throw new SoloRosterException("solo.error.guest");
        }

        var phoneMatches = contacts.findRosterPhoneMatches(input.phone(), input.phone().replaceAll("\\D", ""));
        var telegramMatches = username.isBlank() ? List.<Profile>of() : contacts.findRosterTelegramMatches(username);
        var byTelegram = telegramMatches.stream().findFirst();
        if (telegramMatches.size() > 1 || phoneMatches.size() > 1 || (byTelegram.isPresent() && !phoneMatches.isEmpty()
                && !byTelegram.orElseThrow().id().equals(phoneMatches.get(0).id()))) {
            throw new SoloRosterException("solo.error.contact");
        }
        return phoneMatches.stream().findFirst().or(() -> byTelegram).orElseGet(() ->
                new Profile(null, input.firstName().strip(), input.lastName().strip(), null, input.phone().strip(),
                        username.isBlank() ? null : username, Nivel.SIN_ESPECIFICAR, "es", false,
                        input.playingSide(), true, false, null, null, null));
    }

    public Profile materialize(Profile player) {
        if (player.id() != null) return player;
        return service.crearPerfilInvitado(player.nombre(), player.apellido(), player.telefono(),
                player.telegramUsername(), player.playingSide());
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private String telegram(String value) {
        return value == null ? "" : value.strip().replaceFirst("^@", "");
    }
}
