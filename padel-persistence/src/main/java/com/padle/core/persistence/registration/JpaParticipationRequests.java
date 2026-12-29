package com.padle.core.persistence.registration;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaParticipationRequests implements ParticipationRequestStore {
    private final ParticipationRequestRepository requests;
    private final TournamentRegistrationRepository registrations;
    private final ParticipationRequestMapper mapper;

    @Override
    public Optional<Request> findById(UUID id) {
        return requests.findById(id).map(mapper::toRequest);
    }

    @Override
    public Optional<Long> findTournamentId(UUID id) {
        return requests.findTournamentId(id);
    }

    @Override
    public Optional<Request> findCurrent(long registrationId) {
        return requests.findByRegistrationIdAndSupersededAtIsNull(registrationId).flatMap(this::currentCycle);
    }

    @Override
    public List<Request> findCurrent(Collection<Long> registrationIds) {
        if (registrationIds.isEmpty()) return List.of();
        return requests.findByRegistrationIdInAndSupersededAtIsNull(registrationIds).stream()
                .flatMap(entity -> currentCycle(entity).stream()).toList();
    }

    @Override
    public List<Request> findCurrentForActor(long actorId) {
        return requests.findCurrentForActor(actorId).stream().flatMap(entity -> currentCycle(entity).stream()).toList();
    }

    @Override
    public List<Decline> organizerDeclines(long tournamentId) {
        return requests.findOrganizerDeclines(tournamentId, Trigger.ORGANIZER, ParticipationStatus.DECLINED).stream()
                .map(request -> {
                    var player = request.getRegistration().getPlayer();
                    return new Decline(player.getId(), player.getNombreCompleto(), request.getRespondedAt());
                }).toList();
    }

    private Optional<Request> currentCycle(ParticipationRequest entity) {
        var row = entity.getRegistration();
        var request = mapper.toRequest(entity);
        return request.sameCycle(row.getCancellationVersion(), row.isCancelled()) ? Optional.of(request) : Optional.empty();
    }

    @Override
    @Transactional
    public Optional<UUID> open(long registrationId, Long delegateId, Trigger trigger, OffsetDateTime now) {
        var row = registrations.getReferenceById(registrationId);
        var current = requests.findByRegistrationIdAndSupersededAtIsNull(registrationId);
        if (current.flatMap(this::currentCycle).isPresent()) {
            return Optional.empty();
        }
        current.ifPresent(previous -> {
            previous.supersede(now);
            // Частичный уникальный индекс допускает одну действующую запись на регистрацию.
            requests.flush();
        });
        return Optional.of(requests.save(new ParticipationRequest(row, delegateId, trigger, now)).getId());
    }

    @Override
    @Transactional
    public void close(long registrationId, OffsetDateTime now) {
        requests.findByRegistrationIdAndSupersededAtIsNull(registrationId).ifPresent(request -> request.supersede(now));
    }

    @Override
    @Transactional
    public void respond(UUID id, ParticipationStatus status, long actorId, OffsetDateTime now) {
        requests.getReferenceById(id).respond(status, actorId, now);
    }
}
