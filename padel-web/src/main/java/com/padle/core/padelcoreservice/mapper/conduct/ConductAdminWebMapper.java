package com.padle.core.padelcoreservice.mapper.conduct;

import com.padle.core.application.conduct.points.AdditionalPointCommands;
import com.padle.core.application.conduct.history.ConductHistoryCommands;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults;
import com.padle.core.padelcoreservice.service.conduct.AdditionalPointsService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import com.padle.core.web.admin.AdditionalPointsActions;
import com.padle.core.web.admin.ConductHistoryActions;
import com.padle.core.web.admin.FinishedResultsActions;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ConductAdminWebMapper {
    FinishedResultsActions.Editor editor(FinishedResults.Editor result);

    FinishedResults.Correction correction(FinishedResultsActions.CorrectionRequest request);

    AdditionalPointsActions.Editor editor(AdditionalPointCommands.Editor result);

    AdditionalPointCommands.Change change(AdditionalPointsActions.Change request);

    ConductHistoryActions.Tournament tournament(TournamentDto tournament);

    ConductHistoryActions.Preview preview(ConductHistoryCommands.Preview result);
}
