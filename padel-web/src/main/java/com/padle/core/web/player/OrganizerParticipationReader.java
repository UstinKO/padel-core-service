package com.padle.core.web.player;

import com.padle.core.application.registration.ParticipationStatus;
import java.util.List;

public interface OrganizerParticipationReader {
    List<Status> organizerStatus(long tournamentId, Object principal);

    record Status(Long registrationId, Long playerId, String playerName,
                  ParticipationStatus participationStatus, boolean replacementNeeded) {}
}
