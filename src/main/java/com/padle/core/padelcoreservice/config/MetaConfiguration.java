package com.padle.core.padelcoreservice.config;

import com.padle.core.integrations.marketing.MetaIntegrationConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(MetaIntegrationConfiguration.class)
class MetaConfiguration {
}
