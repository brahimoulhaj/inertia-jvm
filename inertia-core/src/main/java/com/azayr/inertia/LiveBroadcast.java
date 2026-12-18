package com.azayr.inertia;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Builds an Inertia v3 live-prop broadcast payload ({@code __inertia} envelope) so clients apply
 * updated prop values directly from a broadcast event without a partial HTTP reload.
 *
 * <pre>{@code
 * Map<String, Object> payload = Inertia.broadcast("OrderUpdated")
 *         .prop("orders", orders.latest())
 *         .toMap();
 * }</pre>
 */
public final class LiveBroadcast {

    private final String event;
    private final Map<String, Object> props = new LinkedHashMap<>();
    private final Map<String, Object> extra = new LinkedHashMap<>();

    LiveBroadcast(String event) {
        this.event = event;
    }

    /** Adds a prop value to deliver inside {@code __inertia.props}. The value may be {@code null}. */
    public LiveBroadcast prop(String name, Object value) {
        props.put(Objects.requireNonNull(name, "name"), value);
        return this;
    }

    /** Adds multiple prop values to deliver inside {@code __inertia.props}. */
    public LiveBroadcast props(Map<String, ?> values) {
        Objects.requireNonNull(values, "values").forEach(this::prop);
        return this;
    }

    /** Adds a custom top-level field to the broadcast payload alongside {@code __inertia}. */
    public LiveBroadcast with(String key, Object value) {
        Objects.requireNonNull(key, "key");
        if ("__inertia".equals(key)) {
            throw new IllegalArgumentException("Key '__inertia' is reserved for the Inertia envelope");
        }
        extra.put(key, value);
        return this;
    }

    /** Builds the payload map ready to pass to a WebSocket, STOMP, SSE, or Pusher publisher. */
    public Map<String, Object> toMap() {
        Map<String, Object> envelope = new LinkedHashMap<>();
        if (event != null && !event.isBlank()) {
            envelope.put("event", event);
        }
        if (!props.isEmpty()) {
            envelope.put("props", Collections.unmodifiableMap(new LinkedHashMap<>(props)));
        }
        Map<String, Object> payload = new LinkedHashMap<>(extra);
        payload.put("__inertia", Collections.unmodifiableMap(envelope));
        return Collections.unmodifiableMap(payload);
    }

    /** Serializes the payload to a JSON string using the given codec. */
    public String toJson(JsonCodec json) {
        return Objects.requireNonNull(json, "json").write(toMap());
    }
}
