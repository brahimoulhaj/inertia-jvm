package com.azayr.inertia.view;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A plain HTML file with placeholders: {@code {{ inertiaHead }}}, {@code {{ inertia }}} and
 * {@code {{ vite }}}. Placeholders starting with {@code page.} read from the Inertia page object
 * (for example {@code {{ page.component }}} or {@code {{ page.url }}}); any other placeholder prints
 * view data, HTML-escaped, or nothing when unset.
 */
public final class HtmlTemplate implements RootView {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([\\w.-]+)\\s*}}");

    /** Literal text at even positions, placeholder names at odd ones. */
    private final List<String> parts = new ArrayList<>();

    public HtmlTemplate(String html) {
        Matcher matcher = PLACEHOLDER.matcher(html);
        int end = 0;
        while (matcher.find()) {
            parts.add(html.substring(end, matcher.start()));
            parts.add(matcher.group(1));
            end = matcher.end();
        }
        parts.add(html.substring(end));
        for (String required : List.of("inertia", "inertiaHead", "vite")) {
            boolean present = false;
            for (int i = 1; i < parts.size(); i += 2) {
                present |= parts.get(i).equals(required);
            }
            if (!present) {
                throw new IllegalArgumentException("The root template has no {{ " + required + " }} placeholder");
            }
        }
    }

    @Override
    public String render(Context context) {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            html.append(i % 2 == 0 ? parts.get(i) : value(parts.get(i), context));
        }
        return html.toString();
    }

    private static String value(String name, Context context) {
        return switch (name) {
            case "inertia" -> context.body();
            case "inertiaHead" -> context.head();
            case "vite" -> context.assets();
            default -> {
                Object resolved = name.startsWith("page.")
                        ? lookup(context.page(), name.substring("page.".length()))
                        : context.viewData().get(name);
                yield escape(Objects.toString(resolved, ""));
            }
        };
    }

    private static Object lookup(Map<String, Object> root, String path) {
        Object current = root;
        for (String segment : path.split("\\.")) {
            if (current instanceof Map<?, ?> map) {
                current = map.get(segment);
            } else {
                return null;
            }
        }
        return current;
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
