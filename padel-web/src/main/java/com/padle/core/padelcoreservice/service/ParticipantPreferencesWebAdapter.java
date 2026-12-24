package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.player.OrganizerParticipationReader;
import com.padle.core.web.player.ParticipantPreferencesAccess;
import com.padle.core.web.player.PlayingSideDtos;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class ParticipantPreferencesWebAdapter implements ParticipantPreferencesAccess, OrganizerParticipationReader {
    private final ParticipantPreferences preferences;
    private final PlayingSideService sides;
    private final TournamentParticipationService participation;

    @Override
    public List<Status> organizerStatus(long tournamentId, Object principal) {
        return participation.organizerStatus(tournamentId, owner(principal));
    }

    @Override
    public List<PlayingSideDtos.Participant> roster(Object principal, long tournamentId) {
        return preferences.roster(owner(principal), tournamentId);
    }

    @Override
    public PlayingSideDtos.State visit(Authentication authentication) {
        return sides.visit(authentication);
    }

    @Override
    public PlayingSideDtos.State answer(Authentication authentication, PlayingSideDtos.Answer answer) {
        return sides.answer(authentication, answer);
    }

    @Override
    public void defer(Authentication authentication) {
        sides.defer(authentication);
    }

    private static Owner owner(Object principal) {
        // Spring передавал null для principal другого типа. Проверку доступа выполняет текущий сервис.
        return principal instanceof Owner owner ? owner : null;
    }
}
