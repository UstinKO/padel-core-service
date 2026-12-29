package com.padle.core.persistence.registration;

import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParticipationRequestRepository extends JpaRepository<ParticipationRequest, UUID> {
    Optional<ParticipationRequest> findByRegistrationIdAndSupersededAtIsNull(Long registrationId);

    List<ParticipationRequest> findByRegistrationIdInAndSupersededAtIsNull(Collection<Long> registrationIds);

    @Query("""
            select r from ParticipationRequest r join fetch r.registration a join fetch a.player
            where r.supersededAt is null and (a.player.id = :actorId or r.delegatePlayerId = :actorId)
            order by r.requestedAt desc
            """)
    List<ParticipationRequest> findCurrentForActor(Long actorId);

    @Query("""
            select r from ParticipationRequest r join fetch r.registration a join fetch a.player
            where a.tournament.id = :tournamentId and r.trigger = :trigger and r.status = :status
                and r.respondedAt is not null
            order by r.respondedAt desc, r.id
            """)
    List<ParticipationRequest> findOrganizerDeclines(long tournamentId,
            Trigger trigger, ParticipationStatus status);

    @Query("select r.registration.tournament.id from ParticipationRequest r where r.id = :id")
    Optional<Long> findTournamentId(UUID id);

}
