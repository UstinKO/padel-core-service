package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.bracket.ClassicBracketCommands;
import com.padle.core.application.conduct.bracket.ClassicBracketQueries;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({ClassicBracketCommands.class, ClassicBracketQueries.class})
public class ClassicBracketConfiguration {
}
