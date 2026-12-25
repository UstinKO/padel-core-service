package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.results.FinishedResultsCommand;
import com.padle.core.application.conduct.results.FinishedResultsQuery;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({FinishedResultsQuery.class, FinishedResultsCommand.class})
class FinishedResultsConfiguration {
}
