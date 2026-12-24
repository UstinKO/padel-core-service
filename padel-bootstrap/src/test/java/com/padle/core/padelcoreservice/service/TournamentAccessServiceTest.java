package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.bracket.BracketMatchLookup;
import com.padle.core.application.conduct.bracket.MatchType;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentAccessLookup;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.persistence.conduct.bracket.Match;
import com.padle.core.persistence.conduct.bracket.MatchRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourt;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourtRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtMatchResult;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtMatchResultRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRound;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRoundRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
@Transactional
class TournamentAccessServiceTest {

    @Autowired
    private TournamentAccessService tournamentAccessService;
    @Autowired
    private TournamentAccessLookup accessLookup;
    @Autowired
    private ClubAccountService clubAccounts;
    @Autowired
    private TournamentRepository tournamentRepository;
    @Autowired
    private ClubRepository clubRepository;
    @Autowired
    private OwnerFixtures ownerRepository;
    @Autowired
    private PlayerRepository playerRepository;
    @Autowired
    private MatchRepository matchRepository;
    @Autowired
    private TournamentKingOfCourtRepository kingRepository;
    @Autowired
    private KingOfCourtRoundRepository kingRoundRepository;
    @Autowired
    private KingOfCourtCourtRepository kingCourtRepository;
    @Autowired
    private KingOfCourtMatchResultRepository kingResultRepository;
    @Autowired
    private AmericanoRoundRepository americanoRoundRepository;
    @Autowired
    private AmericanoMatchRepository americanoMatchRepository;
    @Autowired
    private AmericanoTeamRepository americanoTeamRepository;

    // ==================== assertCanManageTournament ====================

    @Test
    void superAdmin_puedeGestionarCualquierTorneo() {
        Club clubA = createClub();
        Tournament tournament = createTournament(clubA.getId(), null);
        Owner superAdmin = createOwner(OwnerRole.SUPER_ADMIN, null);

        assertThatCode(() -> tournamentAccessService.assertCanManageTournament(superAdmin, tournament.getId()))
                .doesNotThrowAnyException();
    }

    @Test
    void admin_puedeGestionarCualquierTorneo() {
        Club clubA = createClub();
        Tournament tournament = createTournament(clubA.getId(), null);
        Owner admin = createOwner(OwnerRole.ADMIN, null);

        assertThatCode(() -> tournamentAccessService.assertCanManageTournament(admin, tournament.getId()))
                .doesNotThrowAnyException();
    }

    @Test
    void clubAdmin_puedeGestionarTorneoDeSuPropioClub() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), null);
        Owner clubAdmin = createOwner(OwnerRole.CLUB_ADMIN, club.getId());
        tournament.setOwnerId(clubAdmin.getId());
        Owner sameClubAdmin = createOwner(OwnerRole.CLUB_ADMIN, club.getId());

        assertThatCode(() -> tournamentAccessService.assertCanManageTournament(clubAdmin, tournament.getId()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> tournamentAccessService.assertCanManageTournament(sameClubAdmin, tournament.getId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(accessLookup.findTournament(tournament.getId())).contains(tournament.accessContext());
    }

    @Test
    void clubAdmin_noPuedeGestionarTorneoDeOtroClub() {
        Club clubA = createClub();
        Club clubB = createClub();
        Tournament tournamentOfClubB = createTournament(clubB.getId(), null);
        Owner clubAdminA = createOwner(OwnerRole.CLUB_ADMIN, clubA.getId());

        assertThatThrownBy(() -> tournamentAccessService.assertCanManageTournament(clubAdminA, tournamentOfClubB.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void clubAdmin_sinClubId_noPuedeGestionarNingunTorneo() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), null);
        Owner clubAdminSinClub = createOwner(OwnerRole.CLUB_ADMIN, null);

        assertThatThrownBy(() -> tournamentAccessService.assertCanManageTournament(clubAdminSinClub, tournament.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void organizer_puedeGestionarSuPropioTorneo() {
        Club club = createClub();
        Owner organizer = createOwner(OwnerRole.ORGANIZER, null);
        Tournament tournament = createTournament(club.getId(), organizer.getId());

        assertThatCode(() -> tournamentAccessService.assertCanManageTournament(organizer, tournament.getId()))
                .doesNotThrowAnyException();
    }

    @Test
    void organizer_noPuedeGestionarTorneoDeOtroOrganizer() {
        Club club = createClub();
        Owner ownerOfTournament = createOwner(OwnerRole.ORGANIZER, null);
        Owner otherOrganizer = createOwner(OwnerRole.ORGANIZER, null);
        Tournament tournament = createTournament(club.getId(), ownerOfTournament.getId());

        assertThatThrownBy(() -> tournamentAccessService.assertCanManageTournament(otherOrganizer, tournament.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void bracketMatchUsesItsTournamentOwner() {
        Club club = createClub();
        Owner organizer = createOwner(OwnerRole.ORGANIZER, null);
        Owner other = createOwner(OwnerRole.ORGANIZER, null);
        Tournament tournament = createTournament(club.getId(), organizer.getId(),
                TournamentType.CANCHA_ABIERTA, Modalidad.INDIVIDUAL);
        Match match = matchRepository.save(Match.builder()
                .tournamentId(tournament.getId())
                .ronda(1)
                .partidoNumero(1)
                .tipo(MatchType.INDIVIDUAL)
                .build());

        assertAccess(() -> tournamentAccessService.assertCanManageMatch(organizer, match.getId()),
                () -> tournamentAccessService.assertCanManageMatch(other, match.getId()));
    }

    @Test
    void kingConductRoundAndResultUseTheSameTournamentOwner() {
        Club club = createClub();
        Owner organizer = createOwner(OwnerRole.ORGANIZER, null);
        Owner other = createOwner(OwnerRole.ORGANIZER, null);
        Tournament tournament = createTournament(club.getId(), organizer.getId(),
                TournamentType.KING_OF_COURT, Modalidad.DOBLES);

        TournamentKingOfCourt king = new TournamentKingOfCourt();
        king.setTournament(tournament);
        king.setStartedAt(LocalDateTime.now());
        Long kingId = kingRepository.save(king).getId();
        KingOfCourtRound round = new KingOfCourtRound();
        round.setTournamentKing(king);
        round.setRoundNumber(1);
        Long roundId = kingRoundRepository.save(round).getId();
        KingOfCourtCourt court = new KingOfCourtCourt();
        court.setRound(round);
        court.setCourtNumber(1);
        kingCourtRepository.save(court);
        KingOfCourtMatchResult result = new KingOfCourtMatchResult();
        result.setCourt(court);
        result.setWinnersScore(21);
        result.setLosersScore(15);
        Long resultId = kingResultRepository.save(result).getId();

        assertAccess(() -> tournamentAccessService.assertCanManageKing(organizer, kingId),
                () -> tournamentAccessService.assertCanManageKing(other, kingId));
        assertAccess(() -> tournamentAccessService.assertCanManageKingRound(organizer, roundId),
                () -> tournamentAccessService.assertCanManageKingRound(other, roundId));
        assertAccess(() -> tournamentAccessService.assertCanManageKingResult(organizer, resultId),
                () -> tournamentAccessService.assertCanManageKingResult(other, resultId));
    }

    @ParameterizedTest
    @CsvSource({
            "AMERICANO, INDIVIDUAL, QUALIFICATION",
            "AMERICANO_TEAMS, DOBLES, QUALIFICATION",
            "AMERICANO_TEAMS, DOBLES, PLAYOFF"
    })
    void roundRobinRoundAndMatchUseTheTournamentOwner(TournamentType type, Modalidad mode, TournamentPhase phase) {
        Club club = createClub();
        Owner organizer = createOwner(OwnerRole.ORGANIZER, null);
        Owner other = createOwner(OwnerRole.ORGANIZER, null);
        Tournament tournament = createTournament(club.getId(), organizer.getId(), type, mode);
        boolean doubles = mode == Modalidad.DOBLES;

        AmericanoRound round = americanoRoundRepository.save(AmericanoRound.builder()
                .tournament(tournament)
                .roundNumber(1)
                .status(AmericanoRoundStatus.PENDING)
                .pointsPerMatch(24)
                .isDoubles(doubles)
                .courts(1)
                .phase(phase)
                .build());

        AmericanoMatch match = americanoMatchRepository.save(AmericanoMatch.builder()
                .round(round)
                .tournament(tournament)
                .matchNumber(1)
                .isDoubles(doubles)
                .status(AmericanoRoundStatus.PENDING)
                .build());

        assertAccess(() -> tournamentAccessService.assertCanManageAmericanoRound(organizer, round.getId()),
                () -> tournamentAccessService.assertCanManageAmericanoRound(other, round.getId()));
        assertThat(tournamentAccessService.assertCanManageAmericanoMatch(organizer, match.getId()))
                .isEqualTo(tournament.getId());
        assertThatThrownBy(() -> tournamentAccessService.assertCanManageAmericanoMatch(other, match.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void assertCanManageAmericanoTeam_teamPlayoff_respetaClubDelTorneo() {
        Club clubA = createClub();
        Club clubB = createClub();
        Tournament tournament = createTournament(clubA.getId(), null, TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES);
        PlayerPadel player = createPlayer();

        AmericanoTeam team = americanoTeamRepository.save(AmericanoTeam.builder()
                .tournament(tournament)
                .player1(player)
                .teamNumber(1)
                .build());

        Owner clubAdminA = createOwner(OwnerRole.CLUB_ADMIN, clubA.getId());
        tournament.setOwnerId(clubAdminA.getId());
        Owner clubAdminB = createOwner(OwnerRole.CLUB_ADMIN, clubB.getId());

        assertThatCode(() -> tournamentAccessService.assertCanManageAmericanoTeam(clubAdminA, team.getId()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> tournamentAccessService.assertCanManageAmericanoTeam(clubAdminB, team.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingIdsKeepTheirResourceSpecificErrorsEvenForAnAdmin() {
        Owner admin = createOwner(OwnerRole.SUPER_ADMIN, null);
        long missing = Long.MAX_VALUE;

        assertNotFound(() -> tournamentAccessService.assertCanManageTournament(admin, missing), "Tournament", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageMatch(admin, missing), "Match", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageKing(admin, missing), "King tournament", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageKingRound(admin, missing), "King of Court round", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageKingResult(admin, missing), "King of Court result", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageAmericanoRound(admin, missing), "Round", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageAmericanoMatch(admin, missing), "Match", missing);
        assertNotFound(() -> tournamentAccessService.assertCanManageAmericanoTeam(admin, missing), "Team", missing);
    }

    @Test
    void bracketMatchPointingToMissingTournamentKeepsTournamentError() {
        var bracketMatches = mock(BracketMatchLookup.class);
        var service = new TournamentAccessService(accessLookup, clubAccounts, bracketMatches);
        var admin = createOwner(OwnerRole.SUPER_ADMIN, null);
        long missingTournamentId = Long.MAX_VALUE;
        when(bracketMatches.findTournamentId(41L)).thenReturn(Optional.of(missingTournamentId));

        assertNotFound(() -> service.assertCanManageMatch(admin, 41L), "Tournament", missingTournamentId);
    }

    // ==================== canManage (variante booleana, usada para flags de listados) ====================

    @Test
    void canManage_devuelveBooleanoSinLanzarExcepcion() {
        Club club = createClub();
        Owner clubAdmin = createOwner(OwnerRole.CLUB_ADMIN, club.getId());

        assertThat(tournamentAccessService.canManage(clubAdmin, clubAdmin.getId(), club.getId())).isTrue();
        assertThat(tournamentAccessService.canManage(clubAdmin, clubAdmin.getId() + 1, club.getId())).isFalse();
    }

    // ==================== helpers ====================

    private Club createClub() {
        return clubRepository.save(Club.builder()
                .nombre("Club " + UUID.randomUUID())
                .isActive(true)
                .build());
    }

    private Owner createOwner(OwnerRole role, Long clubId) {
        String suffix = "LFPT376-" + UUID.randomUUID();
        return ownerRepository.save(Owner.builder()
                .email(suffix + "@example.com")
                .password("irrelevant-hash")
                .firstName("Test")
                .lastName("Owner")
                .role(role)
                .clubId(clubId)
                .isActive(true)
                .build());
    }

    private PlayerPadel createPlayer() {
        String suffix = "LFPT376-" + UUID.randomUUID();
        return playerRepository.save(PlayerPadel.builder()
                .nombre("Test")
                .apellido("Player")
                .email(suffix + "@example.com")
                .passwordHash("$2b$12$test")
                .activo(true)
                .emailConfirmado(true)
                .oauth2User(false)
                .preferredLocale("es")
                .nivelJugador(Nivel.C9)
                .build());
    }

    private Tournament createTournament(Long clubId, Long ownerId) {
        return createTournament(clubId, ownerId, TournamentType.AMERICANO, Modalidad.INDIVIDUAL);
    }

    private Tournament createTournament(Long clubId, Long ownerId, TournamentType type, Modalidad mode) {
        String suffix = "LFPT376-" + UUID.randomUUID();
        return tournamentRepository.save(Tournament.builder()
                .clubId(clubId)
                .ownerId(ownerId)
                .nombre("Torneo " + suffix)
                .fechaInicio(LocalDate.now().plusDays(7))
                .horaInicio(LocalTime.of(10, 0))
                .generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.C7)
                .tipo(type)
                .modalidad(mode)
                .cupoMax(8)
                .precio(BigDecimal.ZERO)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("test@example.com")
                .isActive(true)
                .build());
    }

    private static void assertAccess(ThrowingCallable own, ThrowingCallable foreign) {
        assertThatCode(own).doesNotThrowAnyException();
        assertThatThrownBy(foreign).isInstanceOf(AccessDeniedException.class);
    }

    private static void assertNotFound(ThrowingCallable call, String resource, long id) {
        assertThatThrownBy(call).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage(resource + " not found with id: " + id);
    }
}
