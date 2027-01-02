package com.padle.core.padelcoreservice.mapper.conduct;

import com.padle.core.application.conduct.results.FinishedResults;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Change;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Editor;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface FinishedResultsMapper {
    Editor editor(FinishedResults.Editor source);

    List<FinishedResults.Change> changes(List<Change> source);
}
