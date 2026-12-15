package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.conduct.ConductAdminWebMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.web.admin.AdditionalPointsActions;
import com.padle.core.web.admin.ConductHistoryActions;
import com.padle.core.web.admin.FinishedResultsActions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
class ConductAdminWebAdapter implements FinishedResultsActions, AdditionalPointsActions, ConductHistoryActions {
    private final FinishedResultsService results;
    private final AdditionalPointsService points;
    private final TournamentConductHistory history;
    private final TournamentService tournaments;
    private final TournamentAccessService access;
    private final ConductAdminWebMapper mapper;

    @Override
    public void checkAccess(Long tournamentId, Authentication authentication) {
        access.assertCanManageTournament(owner(authentication), tournamentId);
    }

    @Override
    public FinishedResultsActions.Editor editor(Long tournamentId, Authentication authentication) {
        try {
            return mapper.editor(results.editor(tournamentId, owner(authentication)));
        } catch (InvalidStateException failure) {
            throw new Conflict(failure.getMessage(), failure);
        }
    }

    @Override
    public void save(Long tournamentId, CorrectionRequest correction, Authentication authentication) {
        try {
            results.save(tournamentId, mapper.correction(correction), owner(authentication));
        } catch (InvalidStateException failure) {
            throw new Conflict(failure.getMessage(), failure);
        }
    }

    @Override
    public AdditionalPointsActions.Editor editor(Long tournamentId, boolean finishedResults, Authentication authentication) {
        return mapper.editor(points.editor(tournamentId, finishedResults, owner(authentication)));
    }

    @Override
    public void add(Long tournamentId, boolean finishedResults, AdditionalPointsActions.Change change, Authentication authentication) {
        var owner = owner(authentication);
        access.assertCanManageTournament(owner, tournamentId);
        points.add(tournamentId, finishedResults, mapper.change(change), owner);
    }

    @Override
    public void edit(Long tournamentId, boolean finishedResults, UUID id, AdditionalPointsActions.Change change, Authentication authentication) {
        var owner = owner(authentication);
        access.assertCanManageTournament(owner, tournamentId);
        points.edit(tournamentId, finishedResults, id, mapper.change(change), owner);
    }

    @Override
    public void cancel(Long tournamentId, boolean finishedResults, UUID id, Authentication authentication) {
        var owner = owner(authentication);
        access.assertCanManageTournament(owner, tournamentId);
        points.cancel(tournamentId, finishedResults, id, owner);
    }

    @Override
    public Page page(long tournamentId, Optional<Long> version, Authentication authentication) {
        var owner = owner(authentication);
        var versions = history.list(tournamentId, owner);
        var tournament = tournaments.getTournamentDtoById(tournamentId)
                .map(mapper::tournament).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        var preview = version.map(id -> mapper.preview(history.preview(tournamentId, id, owner)));
        return new Page(tournament, versions, preview);
    }

    @Override
    public Optional<String> restoreError(long tournamentId, long versionId, long expectedVersion,
                                         Authentication authentication) {
        try {
            history.restore(tournamentId, versionId, expectedVersion, owner(authentication));
            return Optional.empty();
        } catch (InvalidStateException failure) {
            return Optional.of(failure.getMessage());
        } catch (DataAccessException failure) {
            log.error("Ошибка восстановления турнира {} из версии {}", tournamentId, versionId, failure);
            return Optional.of("conduct.save.error");
        }
    }

    private static Owner owner(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("Forbidden");
        }
        return owner;
    }
}
