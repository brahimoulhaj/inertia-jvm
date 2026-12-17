package com.azayr.inertia.ssr;

import com.azayr.inertia.InertiaRequest;
import com.azayr.inertia.JsonCodec;
import com.azayr.inertia.vite.AssetProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Renders pages with Inertia's Node SSR server, or with the Vite dev server while it runs.
 * A failure is logged and leaves rendering to the client, unless {@code throwOnError} is set.
 */
public final class HttpSsrGateway implements SsrGateway {

    private static final Logger log = LoggerFactory.getLogger(HttpSsrGateway.class);

    private final JsonCodec json;
    private final AssetProvider assets;
    private final String url;
    private final String healthUrl;
    private final Duration timeout;
    private final boolean throwOnError;
    private final Map<String, String> headers;
    private final int retries;
    private final Duration retryDelay;
    private final SsrErrorListener onError;
    private final HttpClient http = HttpClient.newBuilder()
            // HTTP/2 would make the JDK send an Upgrade header, which Vite takes for a WebSocket
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(500))
            .build();

    /** @param url render endpoint of the SSR server, e.g. {@code http://127.0.0.1:13714/render} */
    public HttpSsrGateway(JsonCodec json, AssetProvider assets, String url, Duration timeout,
                          boolean throwOnError) {
        this(builder(json, assets).url(url).timeout(timeout).throwOnError(throwOnError));
    }

    private HttpSsrGateway(Builder builder) {
        this.json = builder.json;
        this.assets = builder.assets;
        this.url = builder.url;
        this.healthUrl = builder.healthUrl != null ? builder.healthUrl : defaultHealthUrl(builder.url);
        this.timeout = builder.timeout;
        this.throwOnError = builder.throwOnError;
        this.headers = Map.copyOf(builder.headers);
        this.retries = builder.retries;
        this.retryDelay = builder.retryDelay;
        this.onError = builder.onError;
    }

    public static Builder builder(JsonCodec json, AssetProvider assets) {
        return new Builder(json, assets);
    }

    @Override
    public Optional<SsrMarkup> render(InertiaRequest request, String pageJson) {
        String target = assets.devServerUrl().map(dev -> dev + "/__inertia_ssr").orElse(url);
        try {
            HttpResponse<String> response = postWithRetries(target, pageJson);
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + " " + describe(response.body()));
            }
            // The dev endpoint answers null while its module graph warms up
            if (!(json.read(response.body()) instanceof Map<?, ?> result)
                    || !(result.get("body") instanceof String body)) {
                return Optional.empty();
            }
            String head = result.get("head") instanceof List<?> elements
                    ? elements.stream().map(String::valueOf).collect(Collectors.joining("\n"))
                    : "";
            return Optional.of(new SsrMarkup(head, body));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            if (onError != null) {
                onError.onError(request, e);
            }
            if (throwOnError) {
                throw new SsrException("Inertia SSR failed at " + target, e);
            }
            log.warn("Inertia SSR failed at {}, the client renders the page instead: {}", target, e.toString());
            return Optional.empty();
        }
    }

    @Override
    public boolean isHealthy() {
        String target = assets.devServerUrl().orElse(healthUrl);
        for (String candidate : candidates(target)) {
            try {
                HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(candidate)).timeout(timeout).GET();
                headers.forEach(req::header);
                HttpResponse<Void> response = http.send(req.build(), HttpResponse.BodyHandlers.discarding());
                return response.statusCode() >= 200 && response.statusCode() < 300;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (IOException e) {
                // try next candidate
            }
        }
        return false;
    }

    private HttpResponse<String> postWithRetries(String target, String body) throws IOException, InterruptedException {
        IOException lastFailure = null;
        for (int attempt = 0; attempt <= retries; attempt++) {
            try {
                HttpResponse<String> response = post(target, body);
                if (response.statusCode() < 500 || attempt == retries) {
                    return response;
                }
                lastFailure = new IOException("HTTP " + response.statusCode() + " " + describe(response.body()));
            } catch (IOException e) {
                lastFailure = e;
                if (attempt == retries) {
                    throw e;
                }
            }
            if (!retryDelay.isZero() && !retryDelay.isNegative()) {
                Thread.sleep(retryDelay.toMillis());
            }
        }
        throw lastFailure;
    }

    private HttpResponse<String> post(String target, String body) throws IOException, InterruptedException {
        ConnectException failure = null;
        for (String candidate : candidates(target)) {
            try {
                HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(candidate))
                        .timeout(timeout)
                        .header("Content-Type", "application/json");
                headers.forEach(req::header);
                return http.send(req.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                        HttpResponse.BodyHandlers.ofString());
            } catch (ConnectException e) {
                failure = e;
            }
        }
        throw failure;
    }

    private static String defaultHealthUrl(String renderUrl) {
        return renderUrl.endsWith("/render")
                ? renderUrl.substring(0, renderUrl.length() - "/render".length()) + "/health"
                : renderUrl;
    }

    /** Vite may bind localhost to only one of ::1 and 127.0.0.1, and Java may try the other. */
    private static List<String> candidates(String target) {
        return "localhost".equals(URI.create(target).getHost())
                ? List.of(target, target.replace("//localhost", "//[::1]"),
                        target.replace("//localhost", "//127.0.0.1"))
                : List.of(target);
    }

    private String describe(String body) {
        try {
            if (json.read(body) instanceof Map<?, ?> error && error.get("error") != null) {
                return error.get("error")
                        + (error.get("sourceLocation") == null ? "" : " at " + error.get("sourceLocation"))
                        + (error.get("hint") == null ? "" : ". " + error.get("hint"));
            }
        } catch (RuntimeException e) {
            // not JSON
        }
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }

    public static final class Builder {

        private final JsonCodec json;
        private final AssetProvider assets;
        private String url = "http://127.0.0.1:13714/render";
        private String healthUrl;
        private Duration timeout = Duration.ofSeconds(3);
        private boolean throwOnError;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private int retries;
        private Duration retryDelay = Duration.ofMillis(100);
        private SsrErrorListener onError;

        private Builder(JsonCodec json, AssetProvider assets) {
            this.json = Objects.requireNonNull(json, "json");
            this.assets = Objects.requireNonNull(assets, "assets");
        }

        public Builder url(String url) {
            this.url = Objects.requireNonNull(url, "url");
            return this;
        }

        public Builder healthUrl(String healthUrl) {
            this.healthUrl = healthUrl;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = Objects.requireNonNull(timeout, "timeout");
            return this;
        }

        public Builder throwOnError(boolean throwOnError) {
            this.throwOnError = throwOnError;
            return this;
        }

        public Builder header(String name, String value) {
            this.headers.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(value, "value"));
            return this;
        }

        public Builder headers(Map<String, String> headers) {
            if (headers != null) {
                headers.forEach(this::header);
            }
            return this;
        }

        public Builder retries(int retries) {
            if (retries < 0) {
                throw new IllegalArgumentException("retries must be >= 0");
            }
            this.retries = retries;
            return this;
        }

        public Builder retryDelay(Duration retryDelay) {
            this.retryDelay = Objects.requireNonNull(retryDelay, "retryDelay");
            return this;
        }

        public Builder onError(SsrErrorListener onError) {
            this.onError = onError;
            return this;
        }

        public HttpSsrGateway build() {
            return new HttpSsrGateway(this);
        }
    }
}
