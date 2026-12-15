package com.azayr.inertia;

import java.util.Collection;
import java.util.Objects;

/**
 * One page of an infinite scroll prop. The client receives it as {@code {"data": [...]}}.
 *
 * @param items    items of this page
 * @param metadata position of this page
 */
public record ScrollPage<T>(Collection<T> items, ScrollMetadata metadata) {

    public ScrollPage {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(metadata, "metadata");
    }

    /** A page of a list numbered from 1, selected by the {@code page} query parameter. */
    public static <T> ScrollPage<T> of(Collection<T> items, int currentPage, boolean hasNext) {
        return of(items, currentPage, hasNext, "page", 1);
    }

    /** A page of a list whose first page is {@code firstPage}. */
    public static <T> ScrollPage<T> of(Collection<T> items, int currentPage, boolean hasNext,
                                       String pageName, int firstPage) {
        return new ScrollPage<>(items, new ScrollMetadata(pageName,
                currentPage > firstPage ? currentPage - 1 : null,
                hasNext ? currentPage + 1 : null,
                currentPage));
    }
}
