package com.azayr.inertia.spring;

import com.azayr.inertia.ssr.SsrGateway;
import com.azayr.inertia.ssr.SsrMarkup;
import com.azayr.inertia.view.RootView;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ApplicationListener;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InertiaAutoConfigurationTest {

    private static final AutoConfigurations CONFIGURATIONS =
            AutoConfigurations.of(InertiaAutoConfiguration.class, JacksonAutoConfiguration.class);
    private final WebApplicationContextRunner web = new WebApplicationContextRunner().withConfiguration(CONFIGURATIONS);

    @Test
    void onlyForServletApplications() {
        new ApplicationContextRunner().withConfiguration(CONFIGURATIONS)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(RootView.class));
    }

    @Test
    void beansCanBeReplaced() {
        RootView custom = context -> "";
        web.withBean(RootView.class, () -> custom)
                .run(context -> assertThat(context.getBean(RootView.class)).isSameAs(custom));
    }

    @Test
    void missingTemplateFailsWithInstructions() {
        web.withPropertyValues("inertia.root-template=classpath:/nope.html").run(context -> assertThat(context)
                .getFailure().rootCause().hasMessageContaining("set inertia.root-template"));
    }

    @Test
    void ssrExcludesPaths() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/render", exchange -> {
            byte[] body = "{\"head\":[],\"body\":\"ssr\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            web.withPropertyValues("inertia.ssr.enabled=true", "inertia.ssr.except=/admin/**",
                    "inertia.ssr.url=http://127.0.0.1:" + server.getAddress().getPort() + "/render").run(context -> {
                SsrGateway ssr = context.getBean(SsrGateway.class);
                assertThat(ssr.render(request("/app/users"), "{}")).contains(new SsrMarkup("", "ssr"));
                assertThat(ssr.render(request("/app/admin/users"), "{}")).isEmpty();
            });
        } finally {
            server.stop(0);
        }
    }

    private static com.azayr.inertia.InertiaRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setContextPath("/app");
        return new com.azayr.inertia.servlet.ServletInertiaRequest((HttpServletRequest) request);
    }

    @Test
    void ssrProcessRestartsAndStops(@TempDir Path dir) throws Exception {
        Path script = Files.writeString(dir.resolve("ssr.sh"), "echo run >> runs.txt\n");
        InertiaSsrProcess process = new InertiaSsrProcess(new InertiaProperties.Process(true, "sh", script));
        process.start();
        assertThat(process.isRunning()).isTrue();
        Path runs = dir.resolve("runs.txt");
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while ((!Files.exists(runs) || Files.readAllLines(runs).size() < 2) && Instant.now().isBefore(deadline)) {
            Thread.sleep(50);
        }
        process.stop();
        int count = Files.readAllLines(runs).size();
        assertThat(count).isGreaterThanOrEqualTo(2);
        assertThat(process.isRunning()).isFalse();
        Thread.sleep(2_500);
        assertThat(Files.readAllLines(runs)).hasSize(count);
    }

    @Test
    void graalSsrGatewayRendersInProcessAndRespectsExcept(@TempDir Path dir) throws Exception {
        Path bundle = Files.writeString(dir.resolve("ssr-bundle.js"), """
                globalThis.__inertiaRender = (pageJson) => JSON.stringify({
                    head: ['<title>Graal</title>'],
                    body: '<div>graal-ssr</div>'
                });
                """);
        web.withPropertyValues(
                "inertia.ssr.graal.enabled=true",
                "inertia.ssr.graal.bundle=file:" + bundle.toAbsolutePath(),
                "inertia.ssr.graal.pool-size=1",
                "inertia.ssr.except=/admin/**"
        ).run(context -> {
            SsrGateway ssr = context.getBean(SsrGateway.class);
            assertThat(ssr.render(request("/app/users"), "{}"))
                    .contains(new SsrMarkup("<title>Graal</title>", "<div>graal-ssr</div>"));
            assertThat(ssr.render(request("/app/admin/users"), "{}")).isEmpty();

            HealthIndicator health = context.getBean("inertiaSsrHealthIndicator", HealthIndicator.class);
            var h = health.health();
            assertThat(h.getStatus()).isEqualTo(Status.UP);
            assertThat(h.getDetails()).containsEntry("engine", "graaljs")
                    .containsEntry("poolSize", 1)
                    .containsEntry("renders", 1L)
                    .containsEntry("errors", 0L);
        });
    }

    @Test
    void ssrHealthIndicatorAndFailureEvent() throws Exception {
        java.util.List<InertiaSsrFailureEvent> events = new java.util.ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/render", exchange -> {
            byte[] err = "{\"error\":\"boom\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, err.length);
            exchange.getResponseBody().write(err);
            exchange.close();
        });
        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            web.withBean(ApplicationListener.class,
                            () -> (ApplicationListener<org.springframework.context.PayloadApplicationEvent<InertiaSsrFailureEvent>>) e -> events.add(e.getPayload()))
                    .withPropertyValues(
                            "inertia.ssr.enabled=true",
                            "inertia.ssr.url=" + base + "/render"
                    ).run(context -> {
                        HealthIndicator health = context.getBean("inertiaSsrHealthIndicator", HealthIndicator.class);
                        assertThat(health.health().getStatus()).isEqualTo(Status.UP);

                        SsrGateway ssr = context.getBean(SsrGateway.class);
                        assertThat(ssr.render(request("/app/users"), "{}")).isEmpty();
                        assertThat(events).hasSize(1);
                        assertThat(events.get(0).error().getMessage()).contains("boom");

                        server.stop(0);
                        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
                    });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rootIdHideSharedKeysAndEnsurePagesExist(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("Home.tsx"), "export default () => null");
        web.withPropertyValues(
                "inertia.vite.enabled=false",
                "inertia.root-id=custom-root",
                "inertia.expose-shared-prop-keys=false",
                "inertia.pages.ensure-exist=true",
                "inertia.pages.paths=" + dir.toAbsolutePath()
        ).run(context -> {
            com.azayr.inertia.InertiaEngine engine = context.getBean(com.azayr.inertia.InertiaEngine.class);
            var html = engine.respond(com.azayr.inertia.Inertia.render("Home"), request("/app/"));
            assertThat(html.body()).contains("<script data-page=\"custom-root\"", "<div id=\"custom-root\"></div>")
                    .doesNotContain("\"sharedProps\"");
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> engine.respond(com.azayr.inertia.Inertia.render("Nope"), request("/app/")))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void encryptHistoryPathsMatchesRouteGroup() {
        web.withPropertyValues(
                "inertia.vite.enabled=false",
                "inertia.encrypt-history-paths=/billing/**,/admin/**"
        ).run(context -> {
            com.azayr.inertia.InertiaEngine engine = context.getBean(com.azayr.inertia.InertiaEngine.class);
            assertThat(engine.respond(com.azayr.inertia.Inertia.render("Billing"), request("/app/billing/invoices")).body())
                    .contains("\"encryptHistory\":true");
            assertThat(engine.respond(com.azayr.inertia.Inertia.render("Home"), request("/app/home")).body())
                    .doesNotContain("\"encryptHistory\"");
        });
    }

    @Test
    void devtoolsDisabledByDefaultAndEnabledByProperty() {
        web.withPropertyValues("inertia.vite.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(com.azayr.inertia.devtools.InertiaDevTools.class));

        web.withPropertyValues("inertia.vite.enabled=false", "inertia.devtools.enabled=true").run(context -> {
            assertThat(context).hasSingleBean(com.azayr.inertia.devtools.InertiaDevTools.class);
            com.azayr.inertia.InertiaEngine engine = context.getBean(com.azayr.inertia.InertiaEngine.class);
            var reply = engine.respond(com.azayr.inertia.Inertia.render("Home"), request("/app/home"));
            String id = reply.headers().get(com.azayr.inertia.InertiaHeaders.DEVTOOLS_ID);
            assertThat(id).isNotBlank();
            var fetched = engine.intercept(request("/app/_inertia/devtools/entries/" + id));
            assertThat(fetched).isPresent();
            assertThat(fetched.get().status()).isEqualTo(200);
            assertThat(fetched.get().body()).contains("\"component\":\"Home\"");
        });
    }

    @Test
    void sseBrokerDisabledByDefaultAndEnabledByProperty() {
        web.withPropertyValues("inertia.vite.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(InertiaSseBroker.class));

        web.withPropertyValues("inertia.vite.enabled=false", "inertia.live.sse.enabled=true").run(context -> {
            assertThat(context).hasSingleBean(InertiaSseBroker.class).hasSingleBean(InertiaSseController.class);
            var mapping = new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();
            mapping.setApplicationContext(context);
            mapping.setEmbeddedValueResolver(context.getBeanFactory()::resolveEmbeddedValue);
            mapping.afterPropertiesSet();
            assertThat(mapping.getHandlerMethods().keySet())
                    .anyMatch(info -> info.getPatternValues().contains("/_inertia/sse/{channel}"));
            InertiaSseBroker broker = context.getBean(InertiaSseBroker.class);
            var emitter = broker.subscribe("articles");
            assertThat(broker.subscriberCount("articles")).isEqualTo(1);
            broker.publish("articles", "ArticlePublished", java.util.Map.of("totalCount", 5));
            emitter.complete();
        });
    }
}
