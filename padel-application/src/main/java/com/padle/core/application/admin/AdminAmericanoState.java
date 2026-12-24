package com.padle.core.application.admin;


public interface AdminAmericanoState {
    int getActivePlayersCount(Long tournamentId);

    boolean isInitialized(Long tournamentId);
}
