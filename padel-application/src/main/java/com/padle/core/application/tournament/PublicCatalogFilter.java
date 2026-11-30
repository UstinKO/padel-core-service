package com.padle.core.application.tournament;

import java.time.LocalDate;

public record PublicCatalogFilter(Long clubId, TournamentType type, Modalidad modality,
        GenderFormat gender, Nivel level, TournamentStatus status, LocalDate from, LocalDate to) {
    public static PublicCatalogFilter dates(LocalDate from, LocalDate to) {
        return new PublicCatalogFilter(null, null, null, null, null, null, from, to);
    }
}
