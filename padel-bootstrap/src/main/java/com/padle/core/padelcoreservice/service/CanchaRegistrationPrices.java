package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaRegistrationCharges;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

@Service
class CanchaRegistrationPrices extends CanchaRegistrationCharges {
    CanchaRegistrationPrices(CanchaBookingLifecycle pricing, MessageSource messages) {
        super(pricing, key -> messages.getMessage(key, null, LocaleContextHolder.getLocale()));
    }
}
