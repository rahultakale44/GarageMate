package com.garagemate.api.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * Generic paginated admin response — mirrors original pagination shape:
 * { data: [...], pagination: { page, limit, total, pages } }
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AdminPageResponse<T> {
    private final List<T> data;
    private final PaginationDto pagination;

    @Getter @Builder
    public static class PaginationDto {
        private final long total;
        private final int  page;
        private final int  limit;
        private final long pages;
    }

    public static <T> AdminPageResponse<T> of(List<T> data, long total, int page, int limit) {
        return AdminPageResponse.<T>builder()
                .data(data)
                .pagination(PaginationDto.builder()
                        .total(total)
                        .page(page)
                        .limit(limit)
                        .pages((long) Math.ceil((double) total / limit))
                        .build())
                .build();
    }
}
