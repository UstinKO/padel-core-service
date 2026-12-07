package com.padle.core.persistence.conduct.americano;

import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.history.ConductResultTarget;
import com.padle.core.application.conduct.history.ConductSubject;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "americano_matches_db")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AmericanoMatch implements ConductResultTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "round_id", nullable = false)
    private AmericanoRound round;

    @ManyToOne
    @JoinColumn(name = "tournament_id", nullable = false)
    private com.padle.core.persistence.tournament.Tournament tournament;

    @Column(name = "match_number", nullable = false)
    private Integer matchNumber; // Номер матча в раунде

    @ManyToOne
    @JoinColumn(name = "team1_player1_id")
    private PlayerPadel team1Player1;

    @ManyToOne
    @JoinColumn(name = "team1_player2_id")
    private PlayerPadel team1Player2; // null для индивидуального

    @ManyToOne
    @JoinColumn(name = "team2_player1_id")
    private PlayerPadel team2Player1;

    @ManyToOne
    @JoinColumn(name = "team2_player2_id")
    private PlayerPadel team2Player2; // null для индивидуального

    @Column(name = "team1_score")
    private Integer team1Score;

    @Column(name = "team2_score")
    private Integer team2Score;

    @Column(name = "is_doubles", nullable = false)
    private Boolean isDoubles;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @Builder.Default
    private AmericanoRoundStatus status = AmericanoRoundStatus.PENDING;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "playoff_play_started")
    @Builder.Default
    private Boolean playoffPlayStarted = false;

    @Column(name = "playoff_pair_changed")
    @Builder.Default
    private Boolean playoffPairChanged = false;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "court_number")
    private Integer courtNumber; // Номер корта

    @Column(name = "note")
    private String note;

    /** ID команды (AmericanoTeam) — используется в AMERICANO_TEAMS */
    @Column(name = "team1_id")
    private Long team1Id;

    @Column(name = "team2_id")
    private Long team2Id;

    @Enumerated(EnumType.STRING)
    @Column(name = "playoff_stage", length = 20)
    private PlayoffStage playoffStage;

    /** Счёт в геймах (для AMERICANO_TEAMS с сетовым форматом) */
    @Column(name = "team1_games")
    private Integer team1Games;

    @Column(name = "team2_games")
    private Integer team2Games;

    /** Матч 1/8 финала (play-in) желательно запустить как можно раньше. */
    @Column(name = "priority", nullable = false)
    @Builder.Default
    private Boolean priority = false;

    /**
     * Play-in матч: id и слот (1|2) четвертьфинального матча, куда сразу после этого матча
     * должен попасть победитель — в отличие от QF→SF/SF→Final, слот фиксирован заранее,
     * а не пересчитывается движком подбора соперников после завершения всей стадии.
     */
    @Column(name = "next_match_id")
    private Long nextMatchId;

    @Column(name = "next_match_slot")
    private Integer nextMatchSlot;

    @Column(name = "placement_start")
    private Integer placementStart;

    @Column(name = "round_robin_request_id")
    private java.util.UUID roundRobinRequestId;

    @Column(name = "pairing_confirmed", nullable = false)
    @Builder.Default
    private Boolean pairingConfirmed = false;

    @Column(name = "pairing_override_reason", length = 500)
    private String pairingOverrideReason;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public void setCourtNumber(Integer courtNumber) {
        this.courtNumber = courtNumber;
        recordCourtAssignment();
    }

    @PrePersist
    @PreUpdate
    void recordCourtAssignment() {
        if (round != null && (round.getPhase() == com.padle.core.application.conduct.americano.TournamentPhase.QUALIFICATION
                || round.getPhase() == com.padle.core.application.conduct.americano.TournamentPhase.PLAYOFF)
                && team1Id != null && team2Id != null && courtNumber != null && courtNumber > 0
                && status == AmericanoRoundStatus.IN_PROGRESS) {
            start();
            if (playoffStage != null) playoffPlayStarted = true;
        }
    }

    // Вспомогательные методы
    public void start() {
        this.status = AmericanoRoundStatus.IN_PROGRESS;
        if (this.startedAt == null) this.startedAt = LocalDateTime.now();
    }

    public void complete(int team1Score, int team2Score) {
        this.team1Score = team1Score;
        this.team2Score = team2Score;
        this.status = AmericanoRoundStatus.COMPLETED;
        if (this.completedAt == null) this.completedAt = LocalDateTime.now();
    }

    public boolean isCompleted() {
        return status == AmericanoRoundStatus.COMPLETED;
    }

    public boolean isInProgress() {
        return status == AmericanoRoundStatus.IN_PROGRESS;
    }

    /** Команды уже в паре и ждут свободного корта — корт ещё не назначен. */
    public boolean isQueued() {
        return status == AmericanoRoundStatus.QUEUED;
    }

    /** Команда занята в любом смысле "не свободна" — играет или стоит в очереди. */
    public boolean isActive() {
        return isInProgress() || isQueued();
    }

    public String getTeam1DisplayName() {
        if (isDoubles) {
            return (team1Player1 != null ? team1Player1.getNombre() + " " + team1Player1.getApellido() : "?") +
                    " / " +
                    (team1Player2 != null ? team1Player2.getNombre() + " " + team1Player2.getApellido() : "?");
        } else {
            return team1Player1 != null ? team1Player1.getNombre() + " " + team1Player1.getApellido() : "?";
        }
    }

    public String getTeam2DisplayName() {
        if (isDoubles) {
            return (team2Player1 != null ? team2Player1.getNombre() + " " + team2Player1.getApellido() : "?") +
                    " / " +
                    (team2Player2 != null ? team2Player2.getNombre() + " " + team2Player2.getApellido() : "?");
        } else {
            return team2Player1 != null ? team2Player1.getNombre() + " " + team2Player1.getApellido() : "?";
        }
    }

    @Override
    public ConductSubject conductSubject() {
        return ConductSubject.AMERICANO_MATCH;
    }

    public record Outcome(Boolean firstWinner) {}

    /** Ничья, неполный счёт и незавершённый матч не имеют победившей стороны. */
    public Outcome outcome() {
        var first = team1Games != null || team2Games != null ? team1Games : team1Score;
        var second = team1Games != null || team2Games != null ? team2Games : team2Score;
        if (!isCompleted() || first == null || second == null || first.equals(second)) {
            return new Outcome(null);
        }
        return new Outcome(first > second);
    }

    public boolean isTeam1Winner() {
        return team1Score != null && team2Score != null && team1Score > team2Score;
    }
}
