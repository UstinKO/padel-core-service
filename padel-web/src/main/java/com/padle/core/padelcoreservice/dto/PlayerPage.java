package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.identity.PlayerDirectory.Page;

import java.util.List;

public record PlayerPage(List<PlayerResponseDto> content, PageInfo pageable, long totalElements,
                         int totalPages, int size, int number, SortInfo sort,
                         boolean first, boolean last, int numberOfElements, boolean empty) {

    public record PageInfo(int pageNumber, int pageSize, SortInfo sort, long offset, boolean paged, boolean unpaged) {}

    public record SortInfo(boolean empty, boolean sorted, boolean unsorted) {}

    public static PlayerPage of(Page page, List<PlayerResponseDto> content) {
        var sort = new SortInfo(!page.sorted(), page.sorted(), !page.sorted());
        var pageable = new PageInfo(page.number(), page.size(), sort, page.offset(), true, false);
        return new PlayerPage(content, pageable, page.totalElements(), page.totalPages(), page.size(),
                page.number(), sort, page.number() == 0, page.number() + 1 >= page.totalPages(),
                content.size(), content.isEmpty());
    }
}
