package com.padle.core.integrations.email;

import com.padle.core.application.notification.EmailDelivery;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.spring6.SpringTemplateEngine;

@Configuration(proxyBeanMethods = false)
public class EmailIntegrationConfiguration {
    @Bean
    EmailDelivery emailDelivery(JavaMailSender sender, SpringTemplateEngine templates,
                                @Value("${app.email.from:noreply@padelcore.com}") String from,
                                @Value("${app.base-url}") String baseUrl,
                                @Value("${app.email.support-address:soporte@1-padel.com}") String supportAddress) {
        return new SmtpEmailDelivery(sender, templates, from, baseUrl, supportAddress);
    }
}
