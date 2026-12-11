package com.padle.core.web.player;

import com.padle.core.application.identity.PlayerProfiles.Profile;

public interface PlayerDashboardReader {
    Page read(Object principal);

    sealed interface Page permits Dashboard, Redirect {}

    record Dashboard(Profile player, int registeredCount, boolean asadoHasSignup,
                     String tournamentsJson, String historicalJson, String myTournamentIdsJson) implements Page {}

    enum Redirect implements Page { LOGIN, ADMIN, LOAD_ERROR }
}
