package com.padle.core.application.conduct.playoff;

public interface PlayoffTeamInput {
    interface NewTeam {
        Long getPlayer1Id();
        String getPlayer1Nombre();
        String getPlayer1Apellido();
        String getPlayer1Telefono();
        Long getPlayer2Id();
        String getPlayer2Nombre();
        String getPlayer2Apellido();
        String getPlayer2Telefono();
        String getRegistrationSource();
        Boolean getHasPaid();
        Boolean getAttended();
        String getAdminComment();
    }

    interface EditTeam {
        Long getPlayer1Id();
        Long getPlayer2Id();
        String getPlayer2Name();
        String getPlayer2Phone();
        String getRegistrationSource();
        Boolean getHasPaid();
        Boolean getAttended();
        String getAdminComment();
    }
}
