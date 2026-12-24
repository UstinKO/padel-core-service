package com.padle.core.padelcoreservice.config;

import com.padle.core.application.telegram.PlayerTelegramEventPayments;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({PlayerTelegramEventPayments.class, PlayerTelegramPaymentInstructions.class, PlayerTelegramTariffs.class})
class TelegramBookingConfiguration {}
