package com.clinic.appointment.api;

import org.springframework.data.domain.Page;

/** Pagination metadata returned alongside paged list data. */
public record PageMetadata(int page, int size, long totalElements, int totalPages) {

    public static PageMetadata from(Page<?> page) {
        return new PageMetadata(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
