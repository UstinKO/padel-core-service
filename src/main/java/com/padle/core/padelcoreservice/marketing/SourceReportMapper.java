package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.SourceReportData;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface SourceReportMapper {
    RegistrationSourceReport.Counts counts(SourceReportData.Counts counts);
    RegistrationSourceReport.Row row(SourceReportData.Row row);
}
