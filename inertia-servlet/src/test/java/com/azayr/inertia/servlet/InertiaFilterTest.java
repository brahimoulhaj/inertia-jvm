package com.azayr.inertia.servlet;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.servlet.test.InertiaServletTest;
import com.azayr.inertia.view.HtmlTemplate;
import com.azayr.inertia.vite.AssetProvider;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs a plain servlet, without Spring, in a real container. */
class InertiaFilterTest {

    @TempDir
    static Path dir;
    private static Tomcat tomcat;
    private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @BeforeAll
    static void start() throws Exception {
        AssetProvider assets = new AssetProvider() {
            @Override public String version() { return "v1"; }
            @Override public String tags(String contextPath) { return "<!-- assets of " + contextPath + " -->"; }
        };
        InertiaEngine engine = InertiaEngine.builder(new JacksonCodec(JsonMapper.builder().build()),
                new HtmlTemplate("{{ inertiaHead }}{{ vite }}{{ inertia }}")).assets(assets).build();

        tomcat = new Tomcat();
        tomcat.setBaseDir(dir.toString());
        tomcat.setPort(0);
        tomcat.getConnector();
        Context context = tomcat.addContext("/app", dir.toString());
        FilterDef filter = new FilterDef();
        filter.setFilterName("inertia");
        filter.setFilter(new InertiaFilter(engine));
        filter.setAsyncSupported("true");
        context.addFilterDef(filter);
        FilterMap mapping = new FilterMap();
        mapping.setFilterName("inertia");
        mapping.addURLPattern("/*");
        mapping.setDispatcher(DispatcherType.REQUEST.name());
        mapping.setDispatcher(DispatcherType.ASYNC.name());
        context.addFilterMap(mapping);
        Tomcat.addServlet(context, "app", new App(engine)).setAsyncSupported(true);
        context.addServletMappingDecoded("/*", "app");
        tomcat.start();
    }

    @AfterAll
    static void stop() throws Exception {
        tomcat.stop();
        tomcat.destroy();
    }

    @SuppressWarnings("serial")
    private static final class App extends HttpServlet {

        private final transient InertiaEngine engine;

        App(InertiaEngine engine) {
            this.engine = engine;
        }

        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
            switch (request.getPathInfo()) {
                case "/page" -> InertiaServlets.send(engine,
                        Inertia.render("Page", Map.of("text", "é", "slow", Inertia.defer(() -> 42))), request, response);
                case "/save" -> InertiaServlets.send(engine,
                        Inertia.redirect("/page").flash("toast", "saved"), request, response);
                case "/redirect" -> response.sendRedirect(request.getParameter("to"));
                case "/manual-redirect" -> {
                    response.setStatus(302);
                    response.setHeader("Location", request.getParameter("to"));
                }
                case "/text" -> response.getWriter().write("text");
                case "/empty" -> { }
                case "/no-content" -> response.setStatus(204);
                case "/error" -> response.sendError(500);
                case "/async" -> {
                    if (request.getDispatcherType() == DispatcherType.ASYNC) {
                        response.sendRedirect("/app/page");
                    } else {
                        AsyncContext async = request.startAsync(request, response);
                        async.start(async::dispatch);
                    }
                }
                default -> response.sendError(404);
            }
        }
    }

    private HttpResponse<String> send(String method, String path, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + tomcat.getConnector().getLocalPort() + "/app" + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (headers.length > 0) {
            request.headers(headers);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> inertia(String method, String path) throws Exception {
        return send(method, path, "X-Inertia", "true", "X-Inertia-Version", "v1",
                "Referer", "http://localhost/app/page?from=1");
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    @Test
    void htmlAndJson() throws Exception {
        HttpResponse<String> html = send("GET", "/page?a=1");
        assertThat(html.body()).startsWith("<!-- assets of /app -->").contains("\"url\":\"/app/page?a=1\"", "é");
        assertThat(html.headers().allValues("Vary")).containsExactly("X-Inertia");

        HttpResponse<String> json = inertia("GET", "/page");
        assertThat(header(json, "X-Inertia")).isEqualTo("true");
        assertThat(header(json, "Content-Type")).startsWith("application/json");
        assertThat(json.body()).startsWith("{\"component\":\"Page\"").contains("é");
        assertThat(json.headers().allValues("Vary")).containsExactly("X-Inertia");
    }

    @Test
    void staleVersion() throws Exception {
        HttpResponse<String> response = send("GET", "/page?a=1", "X-Inertia", "true", "X-Inertia-Version", "old");
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(header(response, "X-Inertia-Location")).startsWith("http://localhost:").endsWith("/app/page?a=1");
    }

    @Test
    void flashSurvivesRedirectAndVersionChange() throws Exception {
        HttpResponse<String> saved = inertia("PUT", "/save");
        assertThat(saved.statusCode()).isEqualTo(303);
        assertThat(header(saved, "Location")).isEqualTo("/app/page");
        assertThat(send("GET", "/page", "X-Inertia", "true", "X-Inertia-Version", "old").statusCode()).isEqualTo(409);
        assertThat(send("GET", "/page").body()).contains("\"flash\":{\"toast\":\"saved\"}");
        assertThat(send("GET", "/page").body()).doesNotContain("flash");
    }

    @Test
    void redirectsIssuedByOtherCode() throws Exception {
        for (String path : new String[]{"/redirect?to=/x", "/manual-redirect?to=/x"}) {
            assertThat(inertia("DELETE", path).statusCode()).as(path).isEqualTo(303);
            assertThat(inertia("GET", path).statusCode()).as(path).isEqualTo(302);
            assertThat(send("DELETE", path).statusCode()).as(path).isEqualTo(302);
            HttpResponse<String> fragment = inertia("GET", path + "%23y");
            assertThat(fragment.statusCode()).as(path).isEqualTo(409);
            assertThat(header(fragment, "X-Inertia-Redirect")).as(path).isEqualTo("/x#y");
            assertThat(header(fragment, "Location")).as(path).isNull();
        }
    }

    @Test
    void asyncRedirect() throws Exception {
        HttpResponse<String> response = inertia("PATCH", "/async");
        assertThat(response.statusCode()).isEqualTo(303);
        assertThat(header(response, "Location")).isEqualTo("/app/page");
    }

    @Test
    void emptyOkGoesBack() throws Exception {
        HttpResponse<String> response = inertia("DELETE", "/empty");
        assertThat(response.statusCode()).isEqualTo(303);
        assertThat(header(response, "Location")).isEqualTo("/app/page?from=1");

        assertThat(send("DELETE", "/empty").statusCode()).isEqualTo(200);
        assertThat(inertia("GET", "/text").body()).isEqualTo("text");
        assertThat(inertia("GET", "/no-content").statusCode()).isEqualTo(204);
        assertThat(inertia("GET", "/error").statusCode()).isEqualTo(500);
    }

    @Test
    void servletTestHelpers() throws Exception {
        JacksonCodec codec = new JacksonCodec(JsonMapper.builder().build());
        URI uri = URI.create("http://localhost:" + tomcat.getConnector().getLocalPort() + "/app/page");
        HttpResponse<String> html = http.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        InertiaServletTest.page(http, html, codec)
                .component("Page")
                .url("/app/page")
                .prop("text", "é")
                .missingProp("slow")
                .deferred("default", "slow")
                .noErrors()
                .loadDeferredProps(deferred -> deferred.prop("slow", 42).missingProp("text"))
                .reloadOnly(java.util.List.of("text"), reloaded -> reloaded.prop("text", "é").missingProp("slow"));
    }
}
