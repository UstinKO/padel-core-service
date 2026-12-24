package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.AvailablePlayerPhone;

import com.padle.core.padelcoreservice.config.GuestClaimContact;
import com.padle.core.application.identity.ClaimPhoneInUseException;
import com.padle.core.application.identity.PlayerContacts;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import com.padle.core.application.identity.PlayerClaimPhone;

@Service
@RequiredArgsConstructor
class PlayerPhoneGuard implements AvailablePlayerPhone {
    static final String LOCK_PREFIX = PlayerClaimPhone.LOCK_PREFIX;

    private final PlayerContacts players;
    private final GuestClaimContact claimContact;
    private final MessageSource messages;

    public void requireAvailable(String phone, Long currentId) {
        if (PlayerClaimPhone.inUse(players, phone, currentId)) {
            throw new ClaimPhoneInUseException(messages.getMessage("account.PHONE_IN_USE", null, LocaleContextHolder.getLocale()),
                    claimContact.url());
        }
    }
}
