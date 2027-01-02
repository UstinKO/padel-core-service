package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerDuplicateAudit;
import com.padle.core.padelcoreservice.annotation.Counted;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.DuplicatesAuditReportDto;
import com.padle.core.padelcoreservice.mapper.PlayerSummaryMapper;
import com.padle.core.web.admin.AdminPlayerAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PlayerDuplicatesAuditService implements AdminPlayerAudit {
    private final PlayerDuplicateAudit audit;
    private final PlayerSummaryMapper mapper;

    @Timed(
            name = "admin.players.duplicates.audit.time",
            description = "Time to compute player duplicates audit report",
            tags = {"service=playerDuplicatesAudit"}
    )
    @Counted(
            name = "admin.players.duplicates.audit.access",
            description = "Player duplicates audit report access count"
    )
    public DuplicatesAuditReportDto buildReport() {
        return mapper.report(audit.buildReport());
    }
}
