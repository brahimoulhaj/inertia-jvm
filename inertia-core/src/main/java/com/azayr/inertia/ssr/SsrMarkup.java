package com.azayr.inertia.ssr;

/**
 * A page rendered on the server.
 *
 * @param head elements for the document head
 * @param body the page object script and the root element with the rendered markup
 */
public record SsrMarkup(String head, String body) {
}
