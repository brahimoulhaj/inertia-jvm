package com.azayr.inertia.ssr.graaljs;

import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.ssr.SsrException;
import com.azayr.inertia.ssr.SsrMarkup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GraalSsrGatewayTest {

    private final JacksonCodec codec = new JacksonCodec(JsonMapper.builder().build());

    private static final String ASYNC_BUNDLE = """
            globalThis.__inertiaRender = async (pageJson) => {
                const page = JSON.parse(pageJson);
                return JSON.stringify({
                    head: ['<title>' + page.props.title + '</title>', '<meta name="description" content="ssr">'],
                    body: '<div id="app"><h1>' + page.component + ': ' + page.props.title + '</h1></div>'
                });
            };
            """;

    @Test
    void rendersAsyncBundleAndJoinsHeadArray() {
        try (GraalSsrGateway gateway = GraalSsrGateway.builder(codec)
                .bundleSource(ASYNC_BUNDLE)
                .poolSize(1)
                .throwOnError(true)
                .build()) {

            String pageJson = codec.write(Map.of(
                    "component", "Users/Index",
                    "props", Map.of("title", "Team Directory"),
                    "url", "/users",
                    "version", "1"));

            Optional<SsrMarkup> result = gateway.render(null, pageJson);
            assertThat(result).isPresent();
            assertThat(result.orElseThrow().head())
                    .isEqualTo("<title>Team Directory</title>\n<meta name=\"description\" content=\"ssr\">");
            assertThat(result.orElseThrow().body())
                    .isEqualTo("<div id=\"app\"><h1>Users/Index: Team Directory</h1></div>");
        }
    }

    @Test
    void loadsBundleFromFileAndSupportsWebShims(@TempDir Path tempDir) throws IOException {
        Path bundle = tempDir.resolve("ssr-bundle.js");
        Files.writeString(bundle, """
                globalThis.__inertiaRender = (pageJson) => {
                    const page = JSON.parse(pageJson);
                    const url = new URL(page.url, 'https://example.test');
                    const bytes = new TextEncoder().encode(url.pathname);
                    return JSON.stringify({
                        head: '<title>' + url.searchParams.get('tab') + '</title>',
                        body: '<p>' + bytes.length + '</p>'
                    });
                };
                """);

        try (GraalSsrGateway gateway = GraalSsrGateway.builder(codec)
                .bundlePath(bundle)
                .poolSize(1)
                .throwOnError(true)
                .build()) {

            String pageJson = codec.write(Map.of("url", "/docs?tab=ssr"));
            SsrMarkup markup = gateway.render(null, pageJson).orElseThrow();
            assertThat(markup.head()).isEqualTo("<title>ssr</title>");
            assertThat(markup.body()).isEqualTo("<p>5</p>");
        }
    }

    @Test
    void fallsBackToClientOnErrorByDefault() {
        String broken = "globalThis.__inertiaRender = async () => { throw new Error('boom'); };";

        try (GraalSsrGateway gateway = GraalSsrGateway.builder(codec)
                .bundleSource(broken)
                .poolSize(1)
                .build()) {

            assertThat(gateway.render(null, "{}")).isEmpty();
        }
    }

    @Test
    void throwsSsrExceptionWhenThrowOnErrorIsEnabled() {
        String broken = "globalThis.__inertiaRender = async () => { throw new Error('boom'); };";

        try (GraalSsrGateway gateway = GraalSsrGateway.builder(codec)
                .bundleSource(broken)
                .poolSize(1)
                .throwOnError(true)
                .build()) {

            assertThatThrownBy(() -> gateway.render(null, "{}"))
                    .isInstanceOf(SsrException.class)
                    .hasMessageContaining("GraalJS SSR failed");
        }
    }

    @Test
    void rendersConcurrentlyAcrossPooledContexts() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try (GraalSsrGateway gateway = GraalSsrGateway.builder(codec)
                .bundleSource(ASYNC_BUNDLE)
                .poolSize(2)
                .throwOnError(true)
                .build()) {

            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                int id = i;
                tasks.add(() -> {
                    String json = codec.write(Map.of(
                            "component", "Page",
                            "props", Map.of("title", "Item " + id)));
                    return gateway.render(null, json).orElseThrow().body();
                });
            }

            List<Future<String>> futures = executor.invokeAll(tasks);
            for (int i = 0; i < 12; i++) {
                assertThat(futures.get(i).get()).contains("Item " + i);
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
