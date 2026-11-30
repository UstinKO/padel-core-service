package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.PublicCatalogFilter;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.application.tournament.TournamentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JpaPublicTournamentCatalog implements PublicTournamentCatalog {
    private static final Sort ORDER = Sort.by("fechaInicio", "horaInicio", "id");
    private final TournamentRepository tournaments;
    private final TournamentListDetails details;
    private final CatalogEventMapper mapper;
    private final EntityManager entities;

    @Override
    public Page page(PublicCatalogFilter filter, int page, int size) {
        return page(PublicCatalogSpecification.matching(filter), page, size);
    }

    @Override
    public Page upcoming(LocalDate today, int limit) {
        var publicEvents = PublicCatalogSpecification.matching(PublicCatalogFilter.dates(today, null));
        return page(publicEvents.and((root, query, builder) ->
                root.get("estado").in(TournamentStatus.PUBLICADO, TournamentStatus.REGISTRO_ABIERTO)), 0, limit);
    }

    private Page page(Specification<Tournament> criteria, int page, int size) {
        var result = tournaments.findAll(criteria, PageRequest.of(page, size, ORDER));
        return new Page(events(result.getContent()), result.getTotalElements(), result.getTotalPages());
    }

    @Override
    public List<Event> calendar(LocalDate from, LocalDate to) {
        return events(tournaments.findAll(PublicCatalogSpecification.matching(PublicCatalogFilter.dates(from, to)), ORDER));
    }

    private List<Event> events(List<Tournament> rows) {
        var byId = details.load(rows.stream().map(mapper::key).toList());
        return rows.stream().map(row -> mapper.event(row, byId.get(row.getId()))).toList();
    }

    @Override
    public List<Participation> participation(long playerId, LocalDate from, LocalDate to) {
        var builder = entities.getCriteriaBuilder();
        var query = builder.createQuery(Participation.class);
        var registration = query.from(TournamentRegistration.class);
        Join<TournamentRegistration, Tournament> event = registration.join("tournament");
        var predicates = new ArrayList<Predicate>();
        predicates.add(PublicCatalogSpecification.listed(event, builder));
        predicates.add(builder.equal(registration.get("player").get("id"), playerId));
        predicates.add(builder.isTrue(registration.get("isActive")));
        predicates.add(registration.get("status").in(RegistrationStatus.CANCELLED, RegistrationStatus.SOLO_EXPIRED).not());
        PublicCatalogSpecification.dates(event, builder, from, to, predicates);
        query.select(builder.construct(Participation.class, event.get("id"), registration.get("status")))
                .where(predicates.toArray(Predicate[]::new));
        return entities.createQuery(query).getResultList();
    }
}
