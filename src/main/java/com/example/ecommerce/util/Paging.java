package com.example.ecommerce.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Page requests within the API's limits, whatever the client asks for. */
public final class Paging {

    public static final int MAX_PAGE_SIZE = 100;

    private Paging() {
    }

    /** Negative pages become the first one and the size is kept between 1 and {@link #MAX_PAGE_SIZE}. */
    public static Pageable of(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), sort);
    }

    /** Newest first by the given timestamp; the id breaks ties, so no row is repeated or skipped between pages. */
    public static Pageable newestFirst(int page, int size, String timestamp) {
        return of(page, size, Sort.by(Sort.Order.desc(timestamp), Sort.Order.desc("id")));
    }
}
