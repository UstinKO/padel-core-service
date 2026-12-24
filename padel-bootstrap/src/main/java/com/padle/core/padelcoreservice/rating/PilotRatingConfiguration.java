package com.padle.core.padelcoreservice.rating;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EloPilotProperties.class)
public class PilotRatingConfiguration { }
