package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoPlayerRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class JpaTournamentCardStore implements TournamentCardStore {
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final TournamentKingOfCourtRepository kings;
    private final AmericanoMatchRepository americanoMatches;
    private final AmericanoRoundRepository americanoRounds;
    private final AmericanoTeamRepository americanoTeams;
    private final AmericanoPlayerRepository americanoPlayers;

    private final TournamentStorageMapper mapper = TournamentStorageMapper.INSTANCE;

    @Override
    public Optional<TournamentCard> find(Long id) {
        return tournaments.findById(id).map(mapper::snapshot);
    }

    @Override
    public Optional<TournamentCard> lock(Long id) {
        return tournaments.lockById(id).map(mapper::snapshot);
    }

    @Override
    public List<TournamentCard> all() {
        return cards(tournaments.findAll());
    }

    @Override
    public List<TournamentCard> forClub(Long clubId) {
        return cards(tournaments.findByClubId(clubId));
    }

    @Override
    public List<TournamentCard> upcoming(TournamentStatus status) {
        return cards(tournaments.findUpcomingActiveTournaments(status));
    }

    @Override
    public List<TournamentCard> withStatus(TournamentStatus status) {
        return cards(tournaments.findByEstado(status));
    }

    @Override
    public List<TournamentCard> search(Long clubId, GenderFormat gender, String level, TournamentType type,
                                       TournamentStatus status) {
        return cards(tournaments.searchTournaments(clubId, gender, level, type, status));
    }

    @Override
    public List<TournamentCard> activeForHome() {
        return cards(tournaments.findActiveForHome());
    }

    @Override
    public List<TournamentCard> active() {
        return cards(tournaments.findByIsActiveTrue());
    }

    @Override
    public List<TournamentCard> activeWithStatuses(List<TournamentStatus> statuses) {
        return cards(tournaments.findByEstadoInAndIsActiveTrue(statuses));
    }

    @Override
    public long activeCount() {
        return tournaments.countByIsActiveTrue();
    }

    @Override
    public long activeCountForClub(Long clubId) {
        return tournaments.countByClubIdAndIsActiveTrue(clubId);
    }

    @Override
    public long activeCountForOwner(Long ownerId) {
        return tournaments.countByOwnerIdAndIsActiveTrue(ownerId);
    }

    @Override
    public long waitlistCount() {
        return registrations.countTotalWaitlist();
    }

    @Override
    public long waitlistCountForClub(Long clubId) {
        return registrations.countTotalWaitlistByClub(clubId);
    }

    @Override
    public long waitlistCountForOwner(Long ownerId) {
        return registrations.countWaitlistByTournamentOwnerId(ownerId);
    }

    @Override
    public Set<Long> participantIdsForOwner(Long ownerId) {
        return registrations.findPlayerIdsByTournamentOwnerId(ownerId);
    }

    @Override
    public List<TournamentCard> recent(int limit) {
        return cards(tournaments.findTopByOrderByCreatedAtDesc(limit));
    }

    @Override
    public List<TournamentCard> recentForClub(Long clubId, int limit) {
        return cards(tournaments.findTopByClubIdOrderByCreatedAtDesc(clubId, limit));
    }

    @Override
    public List<TournamentCard> recentForOwner(Long ownerId) {
        return cards(tournaments.findTop5ByOwnerIdOrderByCreatedAtDesc(ownerId));
    }

    @Override
    public List<TournamentCard> forOwner(Long ownerId) {
        return cards(tournaments.findByOwnerId(ownerId));
    }

    @Override
    public TournamentCard create(TournamentCard.Fields fields, Long ownerId) {
        var tournament = Tournament.builder().createdBy(ownerId).ownerId(ownerId).build();
        mapper.apply(fields, tournament);
        return mapper.snapshot(tournaments.save(tournament));
    }

    @Override
    public long occupiedPairCount(Long tournamentId) {
        return registrations.countConfirmedPairs(tournamentId);
    }

    @Override
    public void update(Long id, TournamentCard.Fields fields) {
        var tournament = tournaments.getReferenceById(id);
        mapper.apply(fields, tournament);
        tournaments.save(tournament);
    }

    @Override
    public TournamentCard changeStatus(Long id, TournamentStatus status) {
        var tournament = tournaments.getReferenceById(id);
        tournament.setEstado(status);
        return mapper.snapshot(tournaments.save(tournament));
    }

    @Override
    public void toggleTest(Long id, boolean testTournament) {
        var tournament = tournaments.getReferenceById(id);
        tournament.setTestTournament(testTournament);
        tournaments.save(tournament);
    }

    @Override
    public void deactivate(Long id) {
        var tournament = tournaments.getReferenceById(id);
        tournament.setIsActive(false);
        tournament.setEstado(TournamentStatus.CANCELADO);
        tournaments.save(tournament);
    }

    @Override
    public void delete(Long id) {
        americanoMatches.deleteAll(americanoMatches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(id));
        americanoRounds.deleteAll(americanoRounds.findByTournamentIdOrderByRoundNumberAsc(id));
        americanoTeams.deleteAll(americanoTeams.findByTournamentId(id));
        americanoPlayers.deleteAll(americanoPlayers.findByTournamentId(id));
        kings.deleteAll(kings.findAllByTournamentId(id));
        registrations.deleteAll(registrations.findByTournamentId(id));
        tournaments.delete(tournaments.getReferenceById(id));
    }

    private List<TournamentCard> cards(List<Tournament> tournaments) {
        return tournaments.stream().map(mapper::snapshot).toList();
    }
}
