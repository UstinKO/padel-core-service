package com.padle.core.padelcoreservice.service;

import com.padle.core.web.registration.PartnerRegistrationLinks;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PartnerRegistrationLinksWebAdapter implements PartnerRegistrationLinks {
    private final com.padle.core.web.player.PlayerPairRegistration registrations;

    @Override
    public void complete(String token) {
        registrations.confirmPartnerRegistration(token);
    }
}
