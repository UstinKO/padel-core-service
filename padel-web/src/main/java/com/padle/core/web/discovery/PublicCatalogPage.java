package com.padle.core.web.discovery;

import java.util.List;

public record PublicCatalogPage(List<PublicTournamentDto> items, int page, int size,
        long totalElements, int totalPages) {
    public PublicCatalogPage { items = List.copyOf(items); }
}
