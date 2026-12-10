package com.padle.core.web.clubs;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ComponentScan(basePackageClasses = ClubWebConfiguration.class)
public class ClubWebConfiguration {
}
