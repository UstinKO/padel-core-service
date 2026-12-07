package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentAccessLookup;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.util.Assert;

@Repository
@RequiredArgsConstructor
public class JpaTournamentAccessLookup implements TournamentAccessLookup {
    private static final String SELECT_CONTEXT = "select new " + TournamentAccessContext.class.getName()
            + "(tournament.id, tournament.ownerId, tournament.clubId) ";

    private final EntityManager entities;

    @Override
    public Optional<TournamentAccessContext> findTournament(Long tournamentId) {
        return find("from Tournament tournament where tournament.id = :id", tournamentId);
    }

    @Override
    public Optional<TournamentAccessContext> findKing(Long kingId) {
        return find("""
                from TournamentKingOfCourt king
                join king.tournament tournament
                where king.id = :id
                """, kingId);
    }

    @Override
    public Optional<TournamentAccessContext> findKingRound(Long roundId) {
        return find("""
                from KingOfCourtRound kingRound
                join kingRound.tournamentKing king
                join king.tournament tournament
                where kingRound.id = :id
                """, roundId);
    }

    @Override
    public Optional<TournamentAccessContext> findKingResult(Long resultId) {
        return find("""
                from KingOfCourtMatchResult result
                join result.court court
                join court.round kingRound
                join kingRound.tournamentKing king
                join king.tournament tournament
                where result.id = :id
                """, resultId);
    }

    @Override
    public Optional<TournamentAccessContext> findAmericanoRound(Long roundId) {
        return find("""
                from AmericanoRound americanoRound
                join americanoRound.tournament tournament
                where americanoRound.id = :id
                """, roundId);
    }

    @Override
    public Optional<TournamentAccessContext> findAmericanoMatch(Long matchId) {
        return find("""
                from AmericanoMatch americanoMatch
                join americanoMatch.tournament tournament
                where americanoMatch.id = :id
                """, matchId);
    }

    @Override
    public Optional<TournamentAccessContext> findAmericanoTeam(Long teamId) {
        return find("""
                from AmericanoTeam team
                join team.tournament tournament
                where team.id = :id
                """, teamId);
    }

    private Optional<TournamentAccessContext> find(String source, Long id) {
        Assert.notNull(id, "The given id must not be null");
        return Optional.ofNullable(entities.createQuery(SELECT_CONTEXT + source, TournamentAccessContext.class)
                .setParameter("id", id)
                .getSingleResultOrNull());
    }
}
