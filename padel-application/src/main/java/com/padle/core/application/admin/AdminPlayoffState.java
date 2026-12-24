package com.padle.core.application.admin;

import java.util.Set;

import java.util.List;

import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;

public interface AdminPlayoffState {
    Set<Long> findConductIds(List<Long> tournamentIds);

    List<Team> getTeams(Long tournamentId);

    boolean isPlayoffStarted(Long tournamentId);

    boolean isQualificationStarted(Long tournamentId);

    boolean isRegisteredAsTeam(Long tournamentId, Long mainPlayerId);
}
