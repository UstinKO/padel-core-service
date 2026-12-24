package com.padle.core.web.player;

import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import java.util.List;

public interface PlayerPairRegistration {
    void replaceCurrentPartner(TournamentDto tournament, Long playerId, Long currentPartnerId, PartnerRegistrationDto candidate);

    void confirmReserveStillActive(String token);

    com.padle.core.web.registration.ReserveActions.Preview previewReserveCancellation(String token);

    void cancelReserveByToken(String token);

    TournamentRegistrationDto acceptPairProposal(String token);

    TournamentRegistrationDto addPartnerToSoloRegistration(Long tournamentId, Long playerId, PartnerRegistrationDto partnerDto);

    boolean canReplaceCurrentPartner(Long tournamentId, Long bookerId);

    TournamentRegistrationDto confirmPartnerRegistration(String token);

    Response declinePairProposal(String token);

    List<LookingForPartnerDto> getLookingForPartnerPlayers(Long tournamentId);

    void proposePair(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId);

    TournamentRegistrationDto registerForDoubleTournament(TournamentDto tournamentDto, Long mainPlayerId, PartnerRegistrationDto partnerDto);

    TournamentRegistrationDto registerSoloForDoubleTournament(Long tournamentId, Long playerId, SoloDoubleRegistrationDto dto);

    TournamentRegistrationDto replacePlayerInPair(TournamentDto tournamentDto, Long oldPlayerId, PartnerRegistrationDto newPlayerDto, String reason);
}
