package com.padle.core.web.player;

import java.util.List;
import org.springframework.security.core.Authentication;

public interface ParticipantPreferencesAccess {
    List<PlayingSideDtos.Participant> roster(Object principal, long tournamentId);

    PlayingSideDtos.State visit(Authentication authentication);

    PlayingSideDtos.State answer(Authentication authentication, PlayingSideDtos.Answer answer);

    void defer(Authentication authentication);
}
