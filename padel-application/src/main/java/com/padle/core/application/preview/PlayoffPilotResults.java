package com.padle.core.application.preview;

import com.padle.core.application.tournament.TournamentStatus;

import java.util.List;

public interface PlayoffPilotResults {
    List<Long> completedQualificationTeamIds(long eventId);

    List<Long> activePlayoffMatchIds(long eventId);

    TournamentStatus tournamentStatus(long eventId);
}
