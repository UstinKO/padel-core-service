package com.padle.core.web.player;

import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import java.time.LocalDateTime;
import java.util.List;

public interface PlayerTournamentOverview {
    record MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                     Integer waitlistPosition, LocalDateTime registrationDate,
                                     ParticipationStatus participationStatus, boolean replacementNeeded) {
        public MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                 Integer waitlistPosition, LocalDateTime registrationDate) {
            this(tournament, registrationStatus, waitlistPosition, registrationDate,
                    ParticipationStatus.NOT_REQUIRED, false);
        }
    }

    record PlayerTournamentsOverview(List<MyTournamentEntry> upcoming, List<TournamentDto> historical) {}

    PlayerTournamentsOverview getMyTournamentsOverview(long playerId);
}
