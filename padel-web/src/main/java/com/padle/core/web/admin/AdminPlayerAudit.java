package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.DuplicatesAuditReportDto;

public interface AdminPlayerAudit {
    DuplicatesAuditReportDto buildReport();
}
