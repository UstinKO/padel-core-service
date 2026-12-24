package com.padle.core.padelcoreservice.dto.americano;

import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AmericanoMatchDto {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnore
    private Long team1WaitingSeconds;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnore
    private Long team2WaitingSeconds;
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private boolean pairingConfirmed;

    private Long id;
    private Long roundId;
    private Long tournamentId;
    private Integer roundNumber;
    private Integer matchNumber;

    // Team 1
    private Long team1Player1Id;
    private String team1Player1Name;
    private String team1Player1LastName;
    private Long team1Player2Id;
    private String team1Player2Name;
    private String team1Player2LastName;
    private String team1DisplayName;

    // Team 2
    private Long team2Player1Id;
    private String team2Player1Name;
    private String team2Player1LastName;
    private Long team2Player2Id;
    private String team2Player2Name;
    private String team2Player2LastName;
    private String team2DisplayName;

    private Integer team1Score;
    private Integer team2Score;
    private Boolean isDoubles;
    private AmericanoRoundStatus status;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private Integer courtNumber;
    private String note;
    private Boolean isCompleted;
    private Boolean isTeam1Winner;

    // AMERICANO_TEAMS: геймы в сете и плей-офф стадия
    private Integer team1Games;
    private Integer team2Games;
    private String playoffStage;
    private Boolean playoffPlayStarted;
    private Long team1Id;
    private Long team2Id;

    /** Постоянный номер команды (не путать с местом/посевом) — виден на всех стадиях турнира. */
    private Integer team1Number;
    private Integer team2Number;

    /** "1-й"/"2-й" квалификационный матч для каждой из двух команд (не сквозной matchNumber раунда). */
    private Integer team1MatchOrdinal;
    private Integer team2MatchOrdinal;

    /** Play-in: матч желательно запустить как можно раньше. */
    private Boolean priority;

    /** Позиция в очереди ожидания корта (1 = следующий) — заполняется только в {@code TeamPlayoffService#getQueue}. */
    private Integer queuePosition;

    /** Сколько минут матч уже ждёт корта — заполняется только в {@code TeamPlayoffService#getQueue}. */
    @JsonIgnore
    private Long waitingMinutes;
}
