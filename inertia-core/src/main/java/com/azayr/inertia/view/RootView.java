package com.azayr.inertia.view;

import com.azayr.inertia.InertiaRequest;

import java.util.Map;

/** Renders the HTML document of a full page load. Implement it to use a template engine. */
@FunctionalInterface
public interface RootView {

    String render(Context context);

    /**
     * Content of the document. {@code head}, {@code body} and {@code assets} are HTML to print unescaped.
     *
     * @param head     elements produced by server-side rendering, possibly empty
     * @param body     page object script and root element
     * @param assets   script and style tags
     * @param viewData values set with {@code withViewData}, to be escaped
     * @param request  the current HTTP request
     * @param page     the Inertia page object ({@code component}, {@code props}, {@code url}, {@code version}, ...)
     */
    record Context(String head, String body, String assets, Map<String, Object> viewData,
                   InertiaRequest request, Map<String, Object> page) {

        public Context(String head, String body, String assets, Map<String, Object> viewData, InertiaRequest request) {
            this(head, body, assets, viewData, request, Map.of());
        }
    }
}
