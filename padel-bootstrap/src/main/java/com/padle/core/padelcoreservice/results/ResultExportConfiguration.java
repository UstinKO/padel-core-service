package com.padle.core.padelcoreservice.results;

import com.padle.core.application.results.ResultExportService;
import com.padle.core.integrations.results.AdminXlsxExportService;
import com.padle.core.integrations.results.ResultFiles;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({ResultExportService.class, ResultFiles.class, AdminXlsxExportService.class})
class ResultExportConfiguration {
}
