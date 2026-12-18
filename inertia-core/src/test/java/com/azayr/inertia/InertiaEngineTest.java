package com.azayr.inertia;

import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.ssr.HttpSsrGateway;
import com.azayr.inertia.ssr.SsrException;
import com.azayr.inertia.view.HtmlTemplate;
import com.azayr.inertia.vite.AssetProvider;
import com.azayr.inertia.vite.ViteAssets;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.azayr.inertia.FakeRequest.get;
import static com.azayr.inertia.FakeRequest.inertia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InertiaEngineTest {

    private static final String TEMPLATE =
            "<title>{{ title }}</title>{{ inertiaHead }}{{ vite }}<body>{{ inertia }}</body>";
    private static final String MANIFEST = """
            {"main.tsx": {"file": "assets/main-1.js", "css": ["assets/main-1.css"], "imports": ["_dep.js"],
                          "dynamicImports": ["Page.tsx"]},
             "_dep.js": {"file": "assets/dep-1.js", "css": ["assets/dep-1.css"]},
             "Page.tsx": {"file": "assets/Page-1.js", "css": ["assets/Page-1.css"]}}""";

    @TempDir
    Path dir;

    private final JacksonCodec json = new JacksonCodec(JsonMapper.builder().build());

    private InertiaEngine.Builder engine() {
        return InertiaEngine.builder(json, new HtmlTemplate(TEMPLATE));
    }

    private ViteAssets vite(String manifest) {
        return new ViteAssets(json, dir.resolve("vite.hot"), "main.tsx",
                () -> manifest == null ? null : new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)),
                null, null);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> page(InertiaReply reply) {
        return (Map<String, Object>) json.read(reply.body());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void htmlEmbedsThePageSafely(boolean mapperEscapesSlashes) {
        JacksonCodec codec = new JacksonCodec(JsonMapper.builder()
                .configure(JsonWriteFeature.ESCAPE_FORWARD_SLASHES, mapperEscapesSlashes).build());
        String hostile = "</script><script>alert(1)</script> \\/ {{ vite }} & é";
        InertiaReply reply = InertiaEngine.builder(codec, new HtmlTemplate(TEMPLATE)).build()
                .respond(Inertia.render("P", Map.of("x", hostile)).withViewData("title", "<b>").status(404), get("/p"));

        assertThat(reply.status()).isEqualTo(404);
        assertThat(reply.headers()).containsEntry("Content-Type", "text/html;charset=UTF-8")
                .containsEntry("Vary", "X-Inertia").doesNotContainKey("X-Inertia");
        String open = "<script data-page=\"app\" type=\"application/json\">";
        assertThat(reply.body()).startsWith("<title>&lt;b&gt;</title>").endsWith("</script>\n<div id=\"app\"></div></body>");
        int start = reply.body().indexOf(open) + open.length();
        String embedded = reply.body().substring(start, reply.body().indexOf("</script>", start));
        Map<?, ?> page = (Map<?, ?>) codec.read(embedded);
        assertThat(((Map<?, ?>) page.get("props")).get("x")).isEqualTo(hostile);
    }

    @Test
    void jsonResponseHeaders() {
        InertiaReply reply = engine().build().respond(Inertia.render("P"), inertia("GET", "/"));
        assertThat(reply.headers()).containsOnly(Map.entry("Vary", "X-Inertia"), Map.entry("X-Inertia", "true"),
                Map.entry("Content-Type", "application/json"));
    }

    @Test
    void staleVersionReloadsOnlyGets() {
        InertiaEngine engine = engine().assets(vite(MANIFEST)).build();
        String version = vite(MANIFEST).version();
        assertThat(version).hasSize(32);

        InertiaReply reply = engine.intercept(inertia("GET", "/a?b=1").with("X-Inertia-Version", "old")).orElseThrow();
        assertThat(reply.status()).isEqualTo(409);
        assertThat(reply.headers()).containsEntry("X-Inertia-Location", "https://example.com/a?b=1")
                .containsEntry("X-Inertia-Version", version).doesNotContainKey("X-Inertia");

        assertThat(engine.intercept(inertia("GET", "/"))).as("missing header").isPresent();
        assertThat(engine.intercept(inertia("GET", "/").with("X-Inertia-Version", version))).isEmpty();
        assertThat(engine.intercept(inertia("POST", "/").with("X-Inertia-Version", "old"))).isEmpty();
        assertThat(engine.intercept(get("/"))).isEmpty();
        assertThat(engine().build().intercept(inertia("GET", "/"))).as("untracked version").isEmpty();
    }

    @Test
    void redirects() {
        InertiaEngine engine = engine().build();
        assertThat(engine.respond(Inertia.redirect("/x"), inertia("DELETE", "/")).status()).isEqualTo(303);
        assertThat(engine.respond(Inertia.redirect("/x"), inertia("POST", "/")).status()).isEqualTo(302);
        assertThat(engine.respond(Inertia.redirect("/x"), new FakeRequest("DELETE", "/")).status()).isEqualTo(302);

        InertiaReply fragment = engine.respond(Inertia.redirect("/x#y"), inertia("GET", "/"));
        assertThat(fragment.status()).isEqualTo(409);
        assertThat(fragment.headers()).containsEntry("X-Inertia-Redirect", "/x#y").doesNotContainKey("Location");
        assertThat(engine.respond(Inertia.redirect("/x#y"), inertia("GET", "/").with("Purpose", "prefetch")).status())
                .isEqualTo(302);

        FakeRequest mounted = inertia("GET", "/app/a");
        mounted.contextPath = "/app";
        assertThat(engine.respond(Inertia.redirect("/x"), mounted).headers()).containsEntry("Location", "/app/x");
    }

    @Test
    void externalLocation() {
        InertiaEngine engine = engine().build();
        InertiaReply reply = engine.respond(Inertia.location("https://pay.test/#x"), inertia("POST", "/"));
        assertThat(reply.status()).isEqualTo(409);
        assertThat(reply.headers()).containsEntry("X-Inertia-Location", "https://pay.test/#x");
        assertThat(engine.respond(Inertia.location("https://pay.test"), get("/")).headers())
                .containsEntry("Location", "https://pay.test");
    }

    @Test
    void backStaysOnThisSite() {
        InertiaEngine engine = engine().build();
        Map<String, String> expected = Map.of(
                "https://example.com/users/new?x=1", "/users/new?x=1",
                "https://evil.test/phish", "/phish",
                "https://evil.test//evil.test/phish", "/fallback",
                "https://evil.test/\\evil.test", "/fallback",
                "https://example.com", "/fallback",
                "garbage", "/fallback");
        expected.forEach((referer, location) -> assertThat(engine.respond(Inertia.back("/fallback"),
                inertia("POST", "/").with("Referer", referer)).headers()).as(referer).containsEntry("Location", location));
        assertThat(engine.respond(Inertia.back(), inertia("POST", "/")).headers()).containsEntry("Location", "/");
    }

    @Test
    void errorsAndFlashSurviveOneRedirect() {
        InertiaEngine engine = engine().build();
        FakeRequest post = inertia("POST", "/users");
        engine.respond(Inertia.back().errors(Map.of("email", List.of("taken", "invalid"))).error("name", "required")
                .flash("toast", "oops").clearHistory().preserveFragment(), post);

        FakeRequest next = inertia("GET", "/users").after(post);
        Map<String, Object> page = page(engine.respond(Inertia.render("U"), next));
        assertThat(page).containsEntry("props", Map.of("errors", Map.of("email", "taken", "name", "required")))
                .containsEntry("flash", Map.of("toast", "oops"))
                .containsEntry("clearHistory", true).containsEntry("preserveFragment", true);
        assertThat(next.session).isEmpty();

        assertThat(page(engine.respond(Inertia.render("U"), inertia("GET", "/users").after(next))))
                .doesNotContainKeys("flash", "clearHistory", "preserveFragment");

        assertThat(page(engine.respond(Inertia.render("U"),
                inertia("GET", "/users").after(post).with("X-Inertia-Error-Bag", "create"))).get("props"))
                .isEqualTo(Map.of("errors", Map.of("create", Map.of("email", "taken", "name", "required"))));
        assertThat(page(engine().allErrors(true).build().respond(Inertia.render("U"),
                inertia("GET", "/users").after(post))).get("props").toString()).contains("[taken, invalid]");
    }

    @Test
    void namedBags() {
        FakeRequest post = inertia("POST", "/");
        engine().build().respond(Inertia.back().errors("login", Map.of("email", "bad")), post);
        assertThat(page(engine().build().respond(Inertia.render("U"), inertia("GET", "/").after(post))).get("props"))
                .isEqualTo(Map.of("errors", Map.of("login", Map.of("email", "bad"))));
    }

    @Test
    void encryptHistoryDefaultAndOverride() {
        InertiaEngine engine = engine().encryptHistory(true).build();
        assertThat(page(engine.respond(Inertia.render("P"), inertia("GET", "/")))).containsEntry("encryptHistory", true);
        assertThat(page(engine.respond(Inertia.render("P").encryptHistory(false), inertia("GET", "/"))))
                .doesNotContainKey("encryptHistory");
    }

    @Test
    void builtAssets() {
        assertThat(vite(MANIFEST).tags("/app")).isEqualTo("""
                <link rel="stylesheet" href="/app/assets/dep-1.css">
                <link rel="stylesheet" href="/app/assets/main-1.css">
                <link rel="modulepreload" href="/app/assets/dep-1.js">
                <script type="module" src="/app/assets/main-1.js"></script>
                """);
        assertThatThrownBy(() -> vite(null).tags("")).hasMessageContaining("build the frontend");
        assertThatThrownBy(() -> vite("{}").tags("")).hasMessageContaining("no entry 'main.tsx'");
    }

    @Test
    void devServerAssets() throws Exception {
        Files.writeString(dir.resolve("vite.hot"), "http://localhost:5174/\n");
        ViteAssets assets = vite(null);
        assertThat(assets.version()).isEqualTo("dev");
        assertThat(assets.tags("/app")).contains("http://localhost:5174/@react-refresh",
                "src=\"http://localhost:5174/@vite/client\"", "src=\"http://localhost:5174/main.tsx\"");
        Files.delete(dir.resolve("vite.hot"));
        assertThat(assets.devServerUrl()).isEmpty();
    }

    @Test
    void templateMustHavePlaceholders() {
        assertThatThrownBy(() -> new HtmlTemplate("<body>{{ inertia }}</body>")).hasMessageContaining("inertiaHead");
    }

    @Test
    void ssrRendersOrFallsBack() throws Exception {
        String[] answer = {"200", "{\"head\":[\"<title>T</title>\"],\"body\":\"<div>$1 {{ vite }}</div>\"}"};
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/render", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = answer[1].getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(Integer.parseInt(answer[0]), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/render";
        InertiaEngine lenient = engine().ssr(ssr(url, false)).build();
        InertiaEngine strict = engine().ssr(ssr(url, true)).build();
        try {
            assertThat(lenient.respond(Inertia.render("P"), get("/")).body())
                    .isEqualTo("<title></title><title>T</title><body><div>$1 {{ vite }}</div></body>");
            assertThat(lenient.respond(Inertia.render("P").withoutSsr(), get("/")).body()).contains("id=\"app\"");

            answer[0] = "500";
            answer[1] = "{\"error\":\"window is not defined\",\"hint\":\"h\"}";
            assertThat(lenient.respond(Inertia.render("P"), get("/")).body()).contains("<div id=\"app\">");
            assertThatThrownBy(() -> strict.respond(Inertia.render("P"), get("/")))
                    .isInstanceOf(SsrException.class).hasRootCauseMessage("HTTP 500 window is not defined. h");
        } finally {
            server.stop(0);
        }
        assertThat(lenient.respond(Inertia.render("P"), get("/")).body()).as("server down").contains("<div id=\"app\">");
    }

    @Test
    void jsonClientsGet422ValidationErrors() {
        InertiaEngine engine = engine().build();
        FakeRequest httpRequest = new FakeRequest("POST", "/users").with("Accept", "application/json");
        Map<String, Object> errors = Map.of("email", List.of("required", "invalid"), "name", "too short");

        InertiaReply reply = engine.validationErrors(errors, httpRequest);
        assertThat(reply.status()).isEqualTo(422);
        assertThat(reply.headers()).containsEntry("Content-Type", "application/json")
                .doesNotContainKey(InertiaHeaders.PRECOGNITION);
        Map<String, Object> body = page(reply);
        assertThat(body.get("message")).isIn("required", "too short");
        assertThat(body.get("errors")).isEqualTo(Map.of("email", List.of("required", "invalid"), "name", List.of("too short")));
        assertThat(httpRequest.session).isEmpty();

        // Inertia.back().errors(...) also produces 422 JSON for non-Inertia JSON clients
        InertiaReply fromRedirect = engine.respond(Inertia.back().error("email", "taken"), httpRequest);
        assertThat(fromRedirect.status()).isEqualTo(422);
        assertThat(page(fromRedirect)).isEqualTo(Map.of("message", "taken", "errors", Map.of("email", List.of("taken"))));

        // Inertia visits still redirect back with session errors
        FakeRequest inertiaVisit = inertia("POST", "/users").with("Referer", "https://example.com/users/new");
        InertiaReply visitReply = engine.validationErrors(Map.of("email", "taken"), inertiaVisit);
        assertThat(visitReply.status()).isEqualTo(302);
        assertThat(visitReply.headers()).containsEntry("Location", "/users/new");
    }

    @Test
    void precognitionValidationAndFiltering() {
        InertiaEngine engine = engine().build();
        FakeRequest precog = new FakeRequest("POST", "/users")
                .with(InertiaHeaders.PRECOGNITION, "true")
                .with("Accept", "application/json");

        // Explicit success
        InertiaReply ok = engine.respond(Inertia.precognition(), precog);
        assertThat(ok.status()).isEqualTo(204);
        assertThat(ok.body()).isEmpty();
        assertThat(ok.headers()).containsEntry(InertiaHeaders.PRECOGNITION, "true")
                .containsEntry(InertiaHeaders.PRECOGNITION_SUCCESS, "true")
                .containsEntry("Vary", InertiaHeaders.PRECOGNITION);

        // Redirect without errors on a Precognition request returns 204 and does not touch session
        InertiaReply redirectOk = engine.respond(Inertia.redirect("/users").flash("msg", "hi"), precog);
        assertThat(redirectOk.status()).isEqualTo(204);
        assertThat(redirectOk.headers()).containsEntry(InertiaHeaders.PRECOGNITION_SUCCESS, "true");
        assertThat(precog.session).isEmpty();

        // Without Precognition-Validate-Only, all errors are returned as 422
        Map<String, List<String>> allErrors = Map.of(
                "name", List.of("required"),
                "email", List.of("invalid"),
                "email_confirmation", List.of("mismatch"),
                "items.0.name", List.of("blank"),
                "items.0.price", List.of("negative"),
                "address.city", List.of("required"));
        InertiaReply failed = engine.validationErrors(allErrors, precog);
        assertThat(failed.status()).isEqualTo(422);
        assertThat(failed.headers()).containsEntry(InertiaHeaders.PRECOGNITION, "true")
                .containsEntry("Vary", InertiaHeaders.PRECOGNITION);
        assertThat((Map<?, ?>) page(failed).get("errors")).hasSize(6);

        // With Precognition-Validate-Only, only matching fields (exact, parent, wildcard) are returned
        FakeRequest filtered = new FakeRequest("POST", "/users")
                .with(InertiaHeaders.PRECOGNITION, "true")
                .with(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY, "email, items.*.name, address");
        assertThat(filtered.precognitionFields()).containsExactly("email", "items.*.name", "address");
        assertThat(filtered.shouldValidate("email")).isTrue();
        assertThat(filtered.shouldValidate("email_confirmation")).isFalse();
        assertThat(filtered.shouldValidate("items.0.name")).isTrue();
        assertThat(filtered.shouldValidate("items.0.price")).isFalse();
        assertThat(filtered.shouldValidate("address.city")).isTrue();

        InertiaReply partial = engine.validationErrors(allErrors, filtered);
        assertThat(partial.status()).isEqualTo(422);
        assertThat(page(partial).get("errors")).isEqualTo(Map.of(
                "email", List.of("invalid"),
                "items.0.name", List.of("blank"),
                "address.city", List.of("required")));

        // When only untouched fields have errors, Precognition succeeds with 204
        FakeRequest untouchedOnly = new FakeRequest("POST", "/users")
                .with(InertiaHeaders.PRECOGNITION, "true")
                .with(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY, "bio");
        InertiaReply passed = engine.respond(Inertia.back().errors(allErrors), untouchedOnly);
        assertThat(passed.status()).isEqualTo(204);
        assertThat(passed.headers()).containsEntry(InertiaHeaders.PRECOGNITION, "true")
                .containsEntry(InertiaHeaders.PRECOGNITION_SUCCESS, "true");
    }

    @Test
    void fallbackHeadAndServerHead() {
        InertiaEngine engine = engine().fallbackHead("<title>Default</title>").build();

        // Fallback head used when SSR is not active
        assertThat(engine.respond(Inertia.render("P"), get("/")).body())
                .startsWith("<title></title><title>Default</title><body>");
        assertThat(engine.respond(Inertia.render("P").fallbackHead("<title>Custom</title>"), get("/")).body())
                .startsWith("<title></title><title>Custom</title><body>");

        // serverHead: sent in props.head on JSON visits and rendered with data-inertia on full HTML loads
        InertiaResponse response = Inertia.render("P")
                .title("Users & Roles")
                .meta("description", "All \"users\"");
        InertiaReply html = engine.respond(response, get("/users"));
        assertThat(html.body()).contains(
                "<title data-inertia=\"server-head-0\">Users &amp; Roles</title>\n"
                        + "<meta data-inertia=\"server-head-1\" name=\"description\" content=\"All &quot;users&quot;\">");

        InertiaReply jsonReply = engine.respond(response, inertia("GET", "/users"));
        assertThat(((Map<?, ?>) page(jsonReply).get("props")).get("head")).isEqualTo(List.of(
                "<title>Users &amp; Roles</title>",
                "<meta name=\"description\" content=\"All &quot;users&quot;\">"));
    }

    @Test
    void ssrCustomHeadersRetriesHealthAndErrorListener() throws Exception {
        java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> seenHeader = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean healthy = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicReference<Throwable> capturedError = new java.util.concurrent.atomic.AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/render", exchange -> {
            seenHeader.set(exchange.getRequestHeaders().getFirst("X-Ssr-Token"));
            exchange.getRequestBody().readAllBytes();
            int n = attempts.incrementAndGet();
            if (n == 1) {
                byte[] err = "{\"error\":\"transient\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(503, err.length);
                exchange.getResponseBody().write(err);
            } else {
                byte[] ok = "{\"head\":[\"<title>OK</title>\"],\"body\":\"<div>ok</div>\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, ok.length);
                exchange.getResponseBody().write(ok);
            }
            exchange.close();
        });
        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(healthy.get() ? 200 : 503, -1);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            HttpSsrGateway gateway = HttpSsrGateway.builder(json, AssetProvider.none())
                    .url(base + "/render")
                    .header("X-Ssr-Token", "secret")
                    .retries(1)
                    .retryDelay(Duration.ofMillis(10))
                    .onError((req, err) -> capturedError.set(err))
                    .build();

            assertThat(gateway.isHealthy()).isTrue();
            healthy.set(false);
            assertThat(gateway.isHealthy()).isFalse();

            // Retries past the first 503 and succeeds on attempt 2, sending custom header
            InertiaReply reply = engine().ssr(gateway).build().respond(Inertia.render("P"), get("/"));
            assertThat(reply.body()).contains("<title>OK</title>", "<div>ok</div>");
            assertThat(attempts.get()).isEqualTo(2);
            assertThat(seenHeader.get()).isEqualTo("secret");
            assertThat(capturedError.get()).isNull();

            // When server is stopped, onError listener is notified
            server.stop(0);
            assertThat(gateway.isHealthy()).isFalse();
            engine().ssr(gateway).build().respond(Inertia.render("P"), get("/"));
            assertThat(capturedError.get()).isNotNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void customRootIdPageInTemplateCustomUrlEnsurePagesAndHideSharedKeys() throws Exception {
        Path pagesDir = Files.createDirectories(dir.resolve("Pages/Users"));
        Files.writeString(pagesDir.resolve("Index.tsx"), "export default function Index() {}");

        InertiaEngine engine = InertiaEngine.builder(
                        json,
                        new HtmlTemplate("<!-- {{ page.component }}:{{ page.url }} -->{{ inertiaHead }}{{ vite }}{{ inertia }}"))
                .rootId("root")
                .assets(AssetProvider.none().withVersion(() -> "v42"))
                .share(req -> Map.of("app", "Acme"))
                .exposeSharedPropKeys(false)
                .urlResolver(req -> "/canonical" + req.url())
                .ensurePagesExist(List.of(dir.resolve("Pages")), List.of(".tsx"))
                .build();

        InertiaReply html = engine.respond(Inertia.render("Users/Index"), get("/users"));
        assertThat(html.body())
                .startsWith("<!-- Users/Index:/canonical/users -->")
                .contains("<script data-page=\"root\" type=\"application/json\">", "<div id=\"root\"></div>");

        // Per-response url() overrides urlResolver, and sharedProps is omitted
        InertiaReply jsonReply = engine.respond(Inertia.render("Users/Index").url("/custom"), inertia("GET", "/users"));
        Map<String, Object> parsed = page(jsonReply);
        assertThat(parsed.get("url")).isEqualTo("/custom");
        assertThat(parsed.get("version")).isEqualTo("v42");
        assertThat(parsed).doesNotContainKey("sharedProps");

        // Missing page component or path traversal fails
        assertThatThrownBy(() -> engine.respond(Inertia.render("Users/Missing"), get("/")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Users/Missing");
        assertThatThrownBy(() -> engine.respond(Inertia.render("../secret"), get("/")))
                .isInstanceOf(IllegalArgumentException.class);

        // When source directory is absent (e.g. inside a packaged Docker JAR), falls back to Vite manifest
        String manifestWithPages = """
                {"main.tsx": {"file": "assets/main-1.js"},
                 "Pages/Articles/Index.tsx": {"file": "assets/Index-1.js"}}""";
        InertiaEngine packaged = engine()
                .assets(vite(manifestWithPages))
                .ensurePagesExist(List.of(dir.resolve("no-such-pages-dir")), List.of(".tsx", ".vue"))
                .build();
        assertThat(packaged.respond(Inertia.render("Articles/Index"), inertia("GET", "/articles")).status())
                .isEqualTo(200);
        assertThatThrownBy(() -> packaged.respond(Inertia.render("Articles/Missing"), inertia("GET", "/articles")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Articles/Missing");
    }

    @Test
    void liveBroadcastBuildsInertiaEnvelope() {
        Map<String, Object> payload = Inertia.broadcast("OrderUpdated")
                .prop("orders", List.of(Map.of("id", 1)))
                .prop("deleted", null)
                .with("orderId", 1)
                .toMap();

        assertThat(payload).containsEntry("orderId", 1);
        @SuppressWarnings("unchecked")
        Map<String, Object> envelope = (Map<String, Object>) payload.get("__inertia");
        assertThat(envelope).containsEntry("event", "OrderUpdated");
        assertThat(envelope.get("props")).isEqualTo(new java.util.LinkedHashMap<>() {{
            put("orders", List.of(Map.of("id", 1)));
            put("deleted", null);
        }});

        String serialized = Inertia.broadcast().props(Map.of("count", 3)).toJson(json);
        assertThat(json.read(serialized)).isEqualTo(Map.of("__inertia", Map.of("props", Map.of("count", 3))));

        assertThatThrownBy(() -> Inertia.broadcast().with("__inertia", "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void devtoolsDiscoveryCorrelationRedactionAndReadApi() {
        var devtools = new com.azayr.inertia.devtools.InertiaDevTools(10, Duration.ofMinutes(5));
        InertiaEngine engine = engine()
                .devtools(devtools)
                .share(req -> Map.of("app", "Acme"))
                .build();

        // 1. Initial full-page HTML on subpath /admin emits headers + discovery script
        FakeRequest initial = get("/admin/users");
        initial.contextPath = "/admin";
        InertiaReply html = engine.respond(
                Inertia.render("Users/Index", Map.of(
                        "name", "Alice",
                        "password", "s3cr3t",
                        "stats", Inertia.defer(() -> 42, "metrics"))),
                initial);
        String rootId = html.headers().get(InertiaHeaders.DEVTOOLS_ID);
        assertThat(rootId).isNotBlank();
        assertThat(html.headers()).containsEntry(InertiaHeaders.DEVTOOLS_PARENT_OUT, rootId)
                .containsEntry(InertiaHeaders.DEVTOOLS_BASE_PATH, "/admin");
        assertThat(html.body()).contains(
                "<script data-inertia-devtools-id data-inertia-devtools-base-path=\"/admin\" type=\"application/json\">\""
                        + rootId + "\"</script>");

        // 2. Follow-up deferred request keeps batch root in Parent-Out
        FakeRequest deferredReq = inertia("GET", "/admin/users")
                .with(InertiaHeaders.PARTIAL_COMPONENT, "Users/Index")
                .with(InertiaHeaders.PARTIAL_DATA, "stats")
                .with(InertiaHeaders.DEVTOOLS_TAB, "tab-1")
                .with(InertiaHeaders.DEVTOOLS_VISIT, "visit-2")
                .with(InertiaHeaders.DEVTOOLS_PARENT, rootId)
                .with(InertiaHeaders.DEVTOOLS_DEFERRED, "1");
        deferredReq.contextPath = "/admin";
        InertiaReply deferredReply = engine.respond(
                Inertia.render("Users/Index", Map.of("stats", Inertia.defer(() -> 42, "metrics"))),
                deferredReq);
        String deferredId = deferredReply.headers().get(InertiaHeaders.DEVTOOLS_ID);
        assertThat(deferredReply.headers()).containsEntry(InertiaHeaders.DEVTOOLS_PARENT_OUT, rootId);

        // 3. Prefetch returns its own id as Parent-Out (does not hijack batch root)
        FakeRequest prefetchReq = inertia("GET", "/admin/other")
                .with("Purpose", "prefetch")
                .with(InertiaHeaders.DEVTOOLS_PARENT, rootId);
        prefetchReq.contextPath = "/admin";
        InertiaReply prefetchReply = engine.respond(Inertia.render("Other"), prefetchReq);
        String prefetchId = prefetchReply.headers().get(InertiaHeaders.DEVTOOLS_ID);
        assertThat(prefetchReply.headers()).containsEntry(InertiaHeaders.DEVTOOLS_PARENT_OUT, prefetchId);

        // 4. Read API: GET /_inertia/devtools/entries/{id}
        FakeRequest fetchInitial = get("/admin/_inertia/devtools/entries/" + rootId);
        fetchInitial.contextPath = "/admin";
        InertiaReply entryReply = engine.intercept(fetchInitial).orElseThrow();
        assertThat(entryReply.status()).isEqualTo(200);
        Map<String, Object> entry = page(entryReply);
        Map<String, Object> meta = (Map<String, Object>) entry.get("__meta");
        assertThat(meta).containsEntry("id", rootId)
                .containsEntry("component", "Users/Index")
                .containsEntry("requestType", "initial")
                .containsEntry("status", 200);
        Map<String, Object> propValues = (Map<String, Object>) entry.get("propValues");
        assertThat(propValues).containsEntry("name", "Alice").containsEntry("password", "[REDACTED]");
        Map<String, Object> propsMeta = (Map<String, Object>) entry.get("props");
        assertThat((Map<String, Object>) propsMeta.get("stats"))
                .containsEntry("inertiaType", "defer")
                .containsEntry("deferGroup", "metrics");

        // Deferred entry has requestType = deferred, batchId = rootId, visitId = visit-2
        FakeRequest fetchDeferred = get("/admin/_inertia/devtools/entries/" + deferredId);
        fetchDeferred.contextPath = "/admin";
        Map<String, Object> deferredMeta = (Map<String, Object>) page(engine.intercept(fetchDeferred).orElseThrow()).get("__meta");
        assertThat(deferredMeta).containsEntry("requestType", "deferred")
                .containsEntry("batchId", rootId)
                .containsEntry("tabUuid", "tab-1")
                .containsEntry("visitId", "visit-2");

        // Unknown id returns 404
        FakeRequest missing = get("/admin/_inertia/devtools/entries/unknown");
        missing.contextPath = "/admin";
        assertThat(engine.intercept(missing).orElseThrow().status()).isEqualTo(404);

        // 5. Read API list + filtering (Read API requests themselves are not recorded -> exactly 3 entries)
        FakeRequest listAll = get("/admin/_inertia/devtools/entries");
        listAll.contextPath = "/admin";
        List<?> allSummaries = (List<?>) json.read(engine.intercept(listAll).orElseThrow().body());
        assertThat(allSummaries).hasSize(3);

        FakeRequest filtered = get("/admin/_inertia/devtools/entries?type=deferred,prefetch&exclude=prefetch");
        filtered.contextPath = "/admin";
        List<Map<String, Object>> onlyDeferred = (List<Map<String, Object>>) json.read(engine.intercept(filtered).orElseThrow().body());
        assertThat(onlyDeferred).hasSize(1);
        assertThat(onlyDeferred.get(0)).containsEntry("id", deferredId);
    }

    private HttpSsrGateway ssr(String url, boolean throwOnError) {
        return new HttpSsrGateway(json, AssetProvider.none(), url, Duration.ofSeconds(2), throwOnError);
    }
}
