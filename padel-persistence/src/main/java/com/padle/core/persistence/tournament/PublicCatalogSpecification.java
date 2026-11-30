package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.PublicCatalogFilter;
import com.padle.core.application.tournament.DeclaredEventLevel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentVisibility;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

final class PublicCatalogSpecification {
    private PublicCatalogSpecification() {}

    static Specification<Tournament> matching(PublicCatalogFilter filter) {
        return (root, query, builder) -> {
            var predicates = new ArrayList<Predicate>();
            predicates.add(listed(root, builder));
            if (filter.clubId() != null) {
                predicates.add(builder.equal(root.get("clubId"), filter.clubId()));
            }
            if (filter.type() != null) {
                predicates.add(builder.equal(root.get("tipo"), filter.type()));
            }
            if (filter.modality() != null) {
                predicates.add(builder.equal(root.get("modalidad"), filter.modality()));
            }
            if (filter.gender() != null) {
                predicates.add(builder.equal(root.get("generoFormato"), filter.gender()));
            }
            if (filter.level() != null) {
                predicates.add(root.get("categoriaNivel").in(DeclaredEventLevel.including(filter.level())));
            }
            if (filter.status() != null) {
                predicates.add(builder.equal(root.get("estado"), filter.status()));
            }
            dates(root, builder, filter.from(), filter.to(), predicates);
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    static Predicate listed(Path<Tournament> event, CriteriaBuilder builder) {
        return builder.and(builder.isTrue(event.get("isActive")),
                builder.or(builder.isNull(event.get("visibilidad")),
                        builder.notEqual(event.get("visibilidad"), TournamentVisibility.SOLO_POR_ENLACE)),
                builder.notEqual(event.get("estado"), TournamentStatus.BORRADOR));
    }

    static void dates(Path<Tournament> event, CriteriaBuilder builder, LocalDate from, LocalDate to,
                      List<Predicate> predicates) {
        if (from != null) predicates.add(builder.greaterThanOrEqualTo(event.get("fechaInicio"), from));
        if (to != null) predicates.add(builder.lessThanOrEqualTo(event.get("fechaInicio"), to));
    }
}
