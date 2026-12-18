package com.azayr.inertia.spring;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.LiveBroadcast;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory Server-Sent Events (SSE) broker for Inertia v3 live props.
 *
 * <p>Enable with {@code inertia.live.sse.enabled=true} to register this bean and expose
 * {@code GET /_inertia/sse/{channel}} (configurable via {@code inertia.live.sse.path}).
 *
 * <pre>{@code
 * sseBroker.publish("articles", "ArticlePublished", Map.of("totalCount", articles.count()));
 * }</pre>
 */
public final class InertiaSseBroker {

    private final long timeoutMs;
    private final Map<String, List<SseEmitter>> channels = new ConcurrentHashMap<>();

    public InertiaSseBroker(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        this.timeoutMs = timeout.isZero() || timeout.isNegative() ? 0L : timeout.toMillis();
    }

    /** Subscribes a browser client to {@code channel} and returns its {@link SseEmitter}. */
    public SseEmitter subscribe(String channel) {
        Objects.requireNonNull(channel, "channel");
        SseEmitter emitter = new SseEmitter(timeoutMs);
        List<SseEmitter> subscribers = channels.computeIfAbsent(channel, k -> new CopyOnWriteArrayList<>());
        subscribers.add(emitter);
        Runnable cleanup = () -> subscribers.remove(emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    /**
     * Broadcasts updated prop values wrapped in an Inertia {@code __inertia} envelope to all
     * subscribers of {@code channel}.
     */
    public void publish(String channel, String event, Map<String, ?> props) {
        publish(channel, event, Inertia.broadcast(event).props(props));
    }

    /** Broadcasts a pre-built {@link LiveBroadcast} envelope to all subscribers of {@code channel}. */
    public void publish(String channel, String event, LiveBroadcast broadcast) {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(broadcast, "broadcast");
        List<SseEmitter> subscribers = channels.get(channel);
        if (subscribers == null || subscribers.isEmpty()) {
            return;
        }
        Map<String, Object> payload = broadcast.toMap();
        for (SseEmitter emitter : subscribers) {
            try {
                emitter.send(SseEmitter.event().name(event).data(payload));
            } catch (IOException | IllegalStateException e) {
                subscribers.remove(emitter);
            }
        }
    }

    /** Number of active SSE subscribers on {@code channel}. */
    public int subscriberCount(String channel) {
        List<SseEmitter> subscribers = channels.get(channel);
        return subscribers == null ? 0 : subscribers.size();
    }
}
