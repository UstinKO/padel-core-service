package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.PairTermsWebMapper;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.web.player.PairTermsActions;
import com.padle.core.web.player.ParticipationPlayerAccess;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
class PairTermsWebAdapter implements PairTermsActions, ParticipationPlayerAccess {
    private final com.padle.core.application.registration.PairBookingTerms terms;
    private final TournamentService tournaments;
    private final com.padle.core.web.player.PlayerPairRegistration registrations;
    private final PairTermsWebMapper mapper;

    @Override
    public long requirePlayerId(Object principal) {
        return SecurityUtils.playerPrincipal(principal)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)).getId();
    }

    @Override
    public Optional<Offer> offer(long tournamentId, long playerId) {
        return terms.offer(tournamentId, playerId).map(mapper::offer);
    }

    @Override
    public BookingTerms bookingTerms(long tournamentId, long playerId) {
        return mapper.bookingTerms(terms.bookingTerms(tournamentId, playerId));
    }

    @Override
    public BookingTerms accept(long tournamentId, long playerId, String token) {
        return mapper.bookingTerms(terms.accept(tournamentId, playerId, token));
    }

    @Override
    public Cancellation cancellation(long tournamentId, long playerId) {
        return mapper.cancellation(terms.cancellation(tournamentId, playerId));
    }

    @Override
    public Cancellation cancel(long tournamentId, long playerId, String token) {
        return mapper.cancellation(tournaments.confirmPairCancellation(tournamentId, playerId, token));
    }

    @Override
    public void replaceSelf(long tournamentId, long playerId, Candidate candidate) {
        var replacement = mapper.candidate(candidate);
        var tournament = requireTournament(tournamentId);
        try {
            registrations.replacePlayerInPair(tournament, playerId, replacement, null);
        } catch (TournamentRegistrationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PAIR_REPLACEMENT_UNAVAILABLE");
        }
    }

    @Override
    public void replacePartner(long tournamentId, long playerId, long currentPartnerId, Candidate candidate) {
        var replacement = mapper.candidate(candidate);
        var tournament = requireTournament(tournamentId);
        try {
            registrations.replaceCurrentPartner(tournament, playerId, currentPartnerId, replacement);
        } catch (TournamentRegistrationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PAIR_REPLACEMENT_UNAVAILABLE");
        }
    }

    private TournamentDto requireTournament(long tournamentId) {
        return tournaments.getTournamentDtoById(tournamentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
