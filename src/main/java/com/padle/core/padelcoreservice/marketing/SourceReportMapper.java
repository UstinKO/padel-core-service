package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.SourceReportReader;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface SourceReportMapper {
    RegistrationSourceReport.Counts counts(SourceReportReader.Counts counts);
    RegistrationSourceReport.Row row(SourceReportReader.Row row);
}
