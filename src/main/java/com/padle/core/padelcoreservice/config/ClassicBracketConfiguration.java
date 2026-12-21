package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.bracket.ClassicBracketCommands;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(ClassicBracketCommands.class)
public class ClassicBracketConfiguration {
}
