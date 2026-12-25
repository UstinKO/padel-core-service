package com.padle.core.padelcoreservice.config;

import com.padle.core.integrations.email.EmailIntegrationConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(EmailIntegrationConfiguration.class)
class EmailConfiguration {
}
