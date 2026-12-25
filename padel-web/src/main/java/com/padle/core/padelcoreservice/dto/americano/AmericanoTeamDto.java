package com.padle.core.padelcoreservice.dto.americano;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import com.padle.core.application.identity.PlayingSide;

import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AmericanoTeamDto {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnore
    private Long waitingSeconds;
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    @JsonIgnore
    private long maximumWaitingSeconds;
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    @JsonIgnore
    private long totalWaitingSeconds;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnore
    private java.time.LocalDateTime waitingSince;


    private Long id;
    private Long tournamentId;
    private Integer teamNumber;
    private Integer currentPosition;
    private String status;

    // Игроки
    private Long player1Id;
    private String player1Name;
    private String player1Email;
    private String player1Phone;
    // Уровень игрока из профиля — для опционального отображения
    // в публичном списке участников (Tournament.mostrarNivel), null если не указан
    // (в т.ч. для гостевого player2 без профиля — player2Nivel).
    private com.padle.core.application.tournament.Nivel player1Nivel;

    private Long player2Id;
    private String player2Name;   // из БД или из поля player2Name
    private String player2Email;
    private String player2Phone;  // из БД или из поля player2Phone
    private com.padle.core.application.tournament.Nivel player2Nivel;

    private String displayName;   // "Иван Иванов / Пётр Петров"

    // Статистика
    private Integer totalScore;
    private Integer matchesPlayed;
    private Integer matchesWon;
    private Integer matchesLost;
    private Integer matchesDrawn;
    private Integer pointsScored;
    private Integer pointsConceded;
    private Integer pointDifference;

    // Статистика сетов/геймов (AMERICANO_TEAMS)
    private Integer setsWon;
    private Integer setsLost;
    private Integer gamesWon;
    private Integer gamesLost;
    private Integer setDifference;
    private Integer gameDifference;

    // Разбивка по квалификационным матчам — заполняется только в getQualRanking()
    private Integer match1GamesWon;
    private Integer match1GamesLost;
    private Integer match2GamesWon;
    private Integer match2GamesLost;

    /** TWO_WINS / SPLIT / TWO_LOSSES / PENDING (ещё не сыграны оба квалификационных матча) */
    private String qualStatus;

    /** PLAYING / WAITING / QUEUED / ADVANCED / ELIMINATED / CHAMPION / RUNNER_UP — текущее положение в турнире */
    private String tournamentStatus;

    /** Позиция в очереди ожидания корта (1 = следующий) — заполняется только когда tournamentStatus == "QUEUED". */
    private Integer queuePosition;

    /** Соперник по уже сформированной, но ещё не назначенной на корт паре. */
    private String queueOpponentName;

    /** Этап плей-офф (имя {@link com.padle.core.application.conduct.americano.PlayoffStage}), на котором команда выбыла — заполняется только когда tournamentStatus == "ELIMINATED". */
    private String eliminatedStage;

    // Данные регистрации (AMERICANO_TEAMS)
    private String registrationSource;
    private Boolean hasPaid;
    private Boolean attended;
    private String adminComment;

    @JsonIgnore
    private PlayingSide player1PlayingSide;

    @JsonIgnore
    private PlayingSide player2PlayingSide;
}