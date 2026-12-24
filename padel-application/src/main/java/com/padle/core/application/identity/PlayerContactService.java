package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerContacts.ContactUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlayerContactService {
    private final PlayerProfiles profiles;
    private final PlayerContacts contacts;
    private final AvailablePlayerPhone phoneGuard;
    private final ContactFormat format;

    public record Contact(String telefono, String telegramUsername) {}

    public interface ContactFormat {
        Contact parse(String phone, String country, String telegram);
    }

    @Transactional
    public Contact update(Long playerId, ContactUpdate request) {
        Contact contact = format.parse(request.telefono(), request.phoneCountry(), request.telegramUsername());
        var player = profiles.findById(playerId).orElseThrow();
        if (!contact.telegramUsername().isEmpty()
                && !contact.telegramUsername().equals(player.telegramUsername())
                && profiles.existsByTelegramUsername(contact.telegramUsername())) {
            throw invalid("TELEGRAM_IN_USE", "telegramUsername");
        }
        phoneGuard.requireAvailable(contact.telefono(), playerId);
        contacts.updateContacts(playerId, contact.telefono(), contact.telegramUsername().isEmpty() ? null : contact.telegramUsername());
        return contact;
    }

    private static ContactValidationException invalid(String code, String field) {
        return new ContactValidationException(code, field);
    }
}
