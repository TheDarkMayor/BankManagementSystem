package com.banking.dto;

import java.util.List;

// Generic paginated response wrapper returned by search endpoints.
public record PagedResponse<T>(
        List<T> content,      // items for the current page
        int page,             // zero-based current page index
        int size,             // requested page size
        long totalElements,   // total matching records across all pages
        int totalPages        // total number of pages
) {}
