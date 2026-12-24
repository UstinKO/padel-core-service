package com.padle.core.padelcoreservice.config;

import com.padle.core.application.ranking.RankingService;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(RankingService.class)
public class ClassicRankingConfiguration {
}
