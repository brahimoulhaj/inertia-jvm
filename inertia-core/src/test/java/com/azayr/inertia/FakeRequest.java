package com.azayr.inertia;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

final class FakeRequest implements InertiaRequest {

    final Map<String, Object> session = new HashMap<>();
    private final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final String method;
    private final String url;
    String contextPath = "";

    FakeRequest(String method, String url) {
        this.method = method;
        this.url = url;
    }

    static FakeRequest get(String url) {
        return new FakeRequest("GET", url);
    }

    static FakeRequest inertia(String method, String url) {
        return new FakeRequest(method, url).with(InertiaHeaders.INERTIA, "true");
    }

    static FakeRequest partial(String component) {
        return inertia("GET", "/").with(InertiaHeaders.PARTIAL_COMPONENT, component);
    }

    FakeRequest with(String header, String value) {
        headers.put(header, value);
        return this;
    }

    /** Continues the session of an earlier request. */
    FakeRequest after(FakeRequest earlier) {
        session.putAll(earlier.session);
        return this;
    }

    @Override public String method() { return method; }
    @Override public String header(String name) { return headers.get(name); }
    @Override public String url() { return url; }
    @Override public String fullUrl() { return "https://example.com" + url; }
    @Override public String contextPath() { return contextPath; }

    @Override
    public InertiaSession session() {
        return new InertiaSession() {
            @Override public Object get(String key) { return session.get(key); }
            @Override public void put(String key, Object value) { session.put(key, value); }
            @Override public void remove(String key) { session.remove(key); }
        };
    }
}
