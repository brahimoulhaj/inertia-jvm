package com.azayr.inertia.spring;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.Prop;
import com.azayr.inertia.ScrollPage;
import org.springframework.data.domain.Slice;

import java.util.function.Supplier;

/**
 * Infinite scroll props for Spring Data:
 * {@code InertiaPages.scroll(() -> posts.findAll(pageable))}.
 */
public final class InertiaPages {

    private InertiaPages() {
    }

    /** Scrolls through slices selected by a zero-based {@code page} parameter, Spring Data's default. */
    public static <T> Prop<ScrollPage<T>> scroll(Supplier<? extends Slice<T>> slice) {
        return scroll(slice, "page", false);
    }

    /**
     * Scrolls through slices.
     *
     * @param pageName   query parameter that selects the page
     * @param oneIndexed whether the parameter counts from 1, as with
     *                   {@code spring.data.web.pageable.one-indexed-parameters}
     */
    public static <T> Prop<ScrollPage<T>> scroll(Supplier<? extends Slice<T>> slice, String pageName,
                                                 boolean oneIndexed) {
        int first = oneIndexed ? 1 : 0;
        return Inertia.scroll(() -> {
            Slice<T> current = slice.get();
            return ScrollPage.of(current.getContent(), current.getNumber() + first, current.hasNext(), pageName, first);
        });
    }
}
