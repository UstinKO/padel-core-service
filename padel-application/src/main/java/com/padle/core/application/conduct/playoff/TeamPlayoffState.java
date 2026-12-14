package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.history.ConductResultTarget;
import com.padle.core.application.registration.RegistrationSource;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Состояние команды проведения в пределах транзакции вызывающего сценария. */
public final class TeamPlayoffState {
    private TeamPlayoffState() {}

    public interface EventState {
        Long getId();
        TournamentType getTipo();
        Modalidad getModalidad();
        TournamentStatus getEstado();
        Integer getCupoMax();
        LocalDate getFechaInicio();
        LocalTime getHoraInicio();
        LocalDateTime getTeamWaitingStartAt();
        LocalDateTime getTeamWaitingPlannedStart();
        LocalDateTime getTeamWaitingFinishedAt();
        void setEstado(TournamentStatus status);
        void setTeamWaitingStartAt(LocalDateTime start);
        void setTeamWaitingFinishedAt(LocalDateTime finish);
    }

    public interface Participant {
        Long getId();
        String getNombreCompleto();
        boolean isActivo();
    }

    public interface RegistrationState {
        Long getId();
        Participant getPlayer();
        Participant getPartner();
        Long getMainPlayerId();
        UUID getPairBookingId();
        Boolean getIsActive();
        Boolean getIsDoubleRegistration();
        RegistrationStatus getStatus();
        String getPartnerFirstName();
        String getPartnerLastName();
        String getPartnerPhone();
        Boolean getAttended();
        Boolean getPartnerAttended();
        LocalDateTime pairReadyAt(RegistrationState partner);
    }

    public interface TeamState {
        Long getId();
        EventState getTournament();
        Participant getPlayer1();
        Participant getPlayer2();
        String getPlayer2Name();
        String getDisplayName();
        Integer getTeamNumber();
        AmericanoPlayerStatus getStatus();
        Integer getMatchesPlayed();
        Integer getMatchesWon();
        Integer getSetsWon();
        Integer getGamesWon();
        Integer getGamesLost();
        Boolean getAttended();
        LocalDateTime getReadyAt();

        void replacePlayer2(Participant participant);
        void setPlayer2Name(String name);
        void setPlayer2Phone(String phone);
        void setStatus(AmericanoPlayerStatus status);
        void setHasPaid(Boolean paid);
        void setAttended(Boolean attended);
        void setReadyAt(LocalDateTime ready);
        void setRegistrationSource(RegistrationSource source);
        void setAdminComment(String comment);
        void setCurrentPosition(Integer position);
        void addSetMatchResult(int scored, int conceded);
        void revertSetMatchResult(int scored, int conceded);
    }

    public interface RoundState extends ConductResultTarget {
        EventState getTournament();
        Integer getRoundNumber();
        String getNote();
        TournamentPhase getPhase();
        AmericanoRoundStatus getStatus();
        Integer getCourts();

        void setStatus(AmericanoRoundStatus status);
        void setNote(String note);
        void replaceMatches(List<MatchState> matches);
        void start();
        void complete();
        boolean isCompleted();
    }

    public interface MatchState extends ConductResultTarget {
        RoundState getRound();
        EventState getTournament();
        Integer getMatchNumber();
        Integer getCourtNumber();
        AmericanoRoundStatus getStatus();
        Long getTeam1Id();
        Long getTeam2Id();
        Participant getTeam1Player1();
        Participant getTeam1Player2();
        Participant getTeam2Player1();
        Participant getTeam2Player2();
        Integer getTeam1Score();
        Integer getTeam2Score();
        Integer getTeam1Games();
        Integer getTeam2Games();
        PlayoffStage getPlayoffStage();
        Boolean getPlayoffPlayStarted();
        Boolean getPlayoffPairChanged();
        Boolean getPairingConfirmed();
        String getPairingOverrideReason();
        Long getNextMatchId();
        Integer getNextMatchSlot();
        LocalDateTime getStartedAt();
        LocalDateTime getCompletedAt();

        void setStatus(AmericanoRoundStatus status);
        void setCourtNumber(Integer court);
        void setTeam1Id(Long team);
        void setTeam2Id(Long team);
        void replaceTeam1Player1(Participant participant);
        void replaceTeam1Player2(Participant participant);
        void replaceTeam2Player1(Participant participant);
        void replaceTeam2Player2(Participant participant);
        void setTeam1Score(Integer score);
        void setTeam2Score(Integer score);
        void setTeam1Games(Integer games);
        void setTeam2Games(Integer games);
        void setPlayoffPlayStarted(Boolean started);
        void setPlayoffPairChanged(Boolean changed);
        void setPairingConfirmed(Boolean confirmed);
        void setPairingOverrideReason(String reason);
        void setNextMatchId(Long nextId);
        void setNextMatchSlot(Integer slot);
        void setStartedAt(LocalDateTime started);
        void setCompletedAt(LocalDateTime completed);
        void setNote(String note);
        void start();
        void complete(int first, int second);
        boolean isCompleted();
        boolean isInProgress();
        boolean isQueued();
        boolean isActive();
        boolean isTeam1Winner();
    }

    @Builder
    public record TeamDraft(EventState tournament, Participant player1, Participant player2,
                            String player2Name, String player2Phone, Integer teamNumber, Integer currentPosition,
                            AmericanoPlayerStatus status, RegistrationSource registrationSource,
                            Boolean hasPaid, Boolean attended, LocalDateTime readyAt) {}

    @Builder
    public record RoundDraft(EventState tournament, Integer roundNumber, AmericanoRoundStatus status,
                             Integer pointsPerMatch, Boolean isDoubles, Integer courts,
                             TournamentPhase phase, String note) {}

    @Builder
    public record MatchDraft(RoundState round, EventState tournament, Integer matchNumber, Long team1Id,
                             Long team2Id, Participant team1Player1, Participant team1Player2,
                             Participant team2Player1, Participant team2Player2, Boolean isDoubles,
                             PlayoffStage playoffStage, Boolean priority, Integer courtNumber,
                             AmericanoRoundStatus status, LocalDateTime startedAt, Boolean pairingConfirmed, String note) {}

    public record PairMember(EventState tournament, Participant player, Participant partner, Long mainPlayerId,
                             UUID pairBookingId, int position, LocalDateTime bookedAt) {}
}
