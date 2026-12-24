package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminRosterMoves;
import com.padle.core.padelcoreservice.annotation.TrackErrors;

import com.padle.core.padelcoreservice.annotation.Counted;

import com.padle.core.padelcoreservice.annotation.Timed;

import com.padle.core.web.player.PlayerPairRegistration;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.PairMembershipCommand;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairReplacementNotices;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.registration.PairTournamentRegistration;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.web.registration.ReserveActions.Preview;
import com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.application.registration.CancellationContext;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DoubleTournamentRegistrationService implements PlayerPairRegistration, AdminRosterMoves.Pairing {

    private final PairTournamentRegistration workflow;
    private final TournamentRegistrationMapper registrationMapper;
    private final TournamentService tournamentService;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Value("${app.admin-email:eugene.g.work@gmail.com}")
    private String adminEmail;

    public DoubleTournamentRegistrationService(
            RegistrationCancellationService cancellations, PlayerProfiles players,
            PlayerContacts contacts, PairRegistrations pairs,
            TournamentRegistrations registrations, PairRegistrationCommand registrationCommand,
            PairMembershipCommand membership, TournamentRegistrationMapper registrationMapper,
            TournamentNotificationService notificationService, EmailService emailService,
            TournamentCardStore tournaments, PairTermsService pairTerms,
            ParticipationRequests participationRequests, PairProposalResponses proposalResponses,
            PairReplacementNotices replacementNotices, MessageSource messageSource,
            TournamentService tournamentService, InternalClubReadPort clubReads,
            PasswordEncoder passwordEncoder) {
        this.registrationMapper = registrationMapper;
        this.tournamentService = tournamentService;
        var journal = new PairTournamentRegistration.Cancellation() {
            public void replacement(TournamentRegistrations.View row, Long actorId, String reason) {
                cancellations.cancel(List.of(Candidate.from(row)), CancellationContext.replacement(actorId), reason);
            }

            public void reserve(TournamentRegistrations.View row, String reason) {
                cancellations.cancel(List.of(Candidate.from(row)), CancellationContext.reserveLink(), reason);
            }
        };
        var texts = new TournamentLevelMessages(messageSource);
        var mail = new PairRegistrationDelivery(emailService, clubReads, () -> baseUrl, () -> adminEmail);
        this.workflow = new PairTournamentRegistration(journal, players, contacts, pairs, registrations,
                registrationCommand, membership, notificationService, mail, tournaments, pairTerms, participationRequests,
                proposalResponses, replacementNotices, texts, id -> tournamentService.processWaitlistForTournament(id),
                clubReads, raw -> passwordEncoder.encode(raw));
    }

    @Timed(
            name = "double.registration.time",
            description = "Time taken to register a pair for tournament",
            percentiles = true,
            tags = {"service=double", "operation=register"}
    )
    @Counted(
            name = "double.registration.attempts",
            description = "Total double registration attempts",
            tags = {"operation=register"}
    )
    @TrackErrors(
            name = "double.registration.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto registerForDoubleTournament(
            TournamentDto tournamentDto,
            Long mainPlayerId,
            PartnerRegistrationDto partnerDto) {
        return registrationMapper.toDto(workflow.registerForDoubleTournament(tournamentDto, mainPlayerId, partnerDto));
    }

    @Timed(
            name = "double.registration.confirm.time",
            description = "Time taken to confirm partner registration",
            tags = {"service=double", "operation=confirm"}
    )
    @Counted(
            name = "double.registration.confirm.attempts",
            description = "Partner confirmation attempts",
            tags = {"operation=confirm"}
    )
    @TrackErrors(
            name = "double.registration.confirm.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto confirmPartnerRegistration(String token) {
        return registrationMapper.toDto(workflow.confirmPartnerRegistration(token));
    }

    @Timed(
            name = "double.registration.replace.time",
            description = "Time taken to replace player in pair",
            percentiles = true,
            tags = {"service=double", "operation=replace"}
    )
    @Counted(
            name = "double.registration.replace.attempts",
            description = "Player replacement attempts",
            tags = {"operation=replace"}
    )
    @TrackErrors(
            name = "double.registration.replace.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto replacePlayerInPair(
            TournamentDto tournamentDto,
            Long oldPlayerId,
            PartnerRegistrationDto newPlayerDto,
            String reason) {
        return registrationMapper.toDto(workflow.replacePlayerInPair(tournamentDto, oldPlayerId, newPlayerDto, reason));
    }

    @Transactional(readOnly = true)
    public boolean canReplaceCurrentPartner(Long tournamentId, Long bookerId) {
        return workflow.canReplaceCurrentPartner(tournamentId, bookerId);
    }

    @Transactional
    public void replaceCurrentPartner(TournamentDto tournamentDto, Long bookerId, Long expectedPartnerId,
                                      PartnerRegistrationDto candidate) {
        workflow.replaceCurrentPartner(tournamentDto, bookerId, expectedPartnerId, candidate);
    }

    @Transactional
    public TournamentRegistrationDto registerSoloForDoubleTournament(
            Long tournamentId, Long playerId, SoloDoubleRegistrationDto dto) {
        return registrationMapper.toDto(workflow.registerSoloForDoubleTournament(tournamentId, playerId, dto));
    }

    @Transactional
    public TournamentRegistrationDto addPartnerToSoloRegistration(
            Long tournamentId, Long playerId, PartnerRegistrationDto partnerDto) {
        return registrationMapper.toDto(workflow.addPartnerToSoloRegistration(tournamentId, playerId, partnerDto));
    }

    @Transactional(readOnly = true)
    public List<LookingForPartnerDto> getLookingForPartnerPlayers(Long tournamentId) {
        return workflow.getLookingForPartnerPlayers(tournamentId).stream().map(registrationMapper::toLookingDto).toList();
    }

    @Transactional
    public void proposePair(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId) {
        workflow.proposePair(tournamentId, proposerPlayerId, targetRegistrationId);
    }

    @Transactional
    public TournamentRegistrationDto acceptPairProposal(String token) {
        return registrationMapper.toDto(workflow.acceptPairProposal(token));
    }

    @Transactional
    public Response declinePairProposal(String token) {
        return workflow.declinePairProposal(token);
    }

    @Transactional(readOnly = true)
    public void confirmReserveStillActive(String token) {
        workflow.confirmReserveStillActive(token);
    }

    @Transactional(readOnly = true)
    public Preview previewReserveCancellation(String token) {
        return registrationMapper.toPreview(workflow.previewReserveCancellation(token));
    }

    @Transactional
    public void cancelReserveByToken(String token) {
        workflow.cancelReserveByToken(token);
    }

    @Transactional
    public RegistrationStatus adminPairSoloPlayers(long tournamentId, long firstId, long secondId, Owner owner) {
        return workflow.pairSoloPlayers(tournamentService.lockAdministrativeRegistrationTournament(tournamentId, owner), firstId, secondId);
    }
}
