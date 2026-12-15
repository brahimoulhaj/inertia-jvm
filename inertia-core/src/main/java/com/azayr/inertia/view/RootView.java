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
     */
    record Context(String head, String body, String assets, Map<String, Object> viewData, InertiaRequest request) {
    }
}
