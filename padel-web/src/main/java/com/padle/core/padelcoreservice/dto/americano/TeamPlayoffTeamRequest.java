package com.padle.core.padelcoreservice.dto.americano;

import com.padle.core.application.conduct.playoff.PlayoffTeamInput;
import lombok.Data;

@Data
public class TeamPlayoffTeamRequest implements PlayoffTeamInput.EditTeam {
    private Long player1Id;
    private Long player2Id;
    private String player2Name;
    private String player2Phone;
    private String registrationSource;
    private Boolean hasPaid;
    private Boolean attended;
    private String adminComment;
}
