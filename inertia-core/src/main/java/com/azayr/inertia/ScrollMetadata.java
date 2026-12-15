package com.azayr.inertia;

/**
 * Pagination state of an infinite scroll prop. Pages are numbers or cursor strings, {@code null}
 * when there is none.
 *
 * @param pageName query parameter that selects a page
 */
public record ScrollMetadata(String pageName, Object previousPage, Object nextPage, Object currentPage) {

    public ScrollMetadata {
        // The client tests pages for truthiness, so a numeric page 0 would read as "no page".
        previousPage = zeroSafe(previousPage);
        nextPage = zeroSafe(nextPage);
    }

    private static Object zeroSafe(Object page) {
        return page instanceof Number n && n.longValue() == 0 ? "0" : page;
    }
}
