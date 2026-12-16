package com.azayr.inertia;

import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.view.RootView;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static com.azayr.inertia.FakeRequest.inertia;
import static com.azayr.inertia.FakeRequest.partial;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PropsTest {

    private final JacksonCodec json = new JacksonCodec(JsonMapper.builder().build());
    private final RootView view = context -> context.body();

    private Map<String, Object> page(InertiaResponse response, InertiaRequest request, InertiaSharedProps... shared) {
        InertiaEngine.Builder builder = InertiaEngine.builder(json, view);
        for (InertiaSharedProps s : shared) {
            builder.share(s);
        }
        return parse(builder.build().respond(response, request).body());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String body) {
        return (Map<String, Object>) json.read(body);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> props(Map<String, Object> page) {
        return (Map<String, Object>) page.get("props");
    }

    private static <T> Supplier<T> never() {
        return () -> {
            throw new AssertionError("evaluated a prop that was not sent");
        };
    }

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return map;
    }

    record Form(@JsonProperty("first_name") String firstName, Prop<String> slow) {
    }

    @Test
    void minimalPage() {
        Map<String, Object> page = page(Inertia.render("Home"), inertia("GET", "/a?b=1"));

        assertThat(page).isEqualTo(map("component", "Home", "props", map("errors", map()),
                "url", "/a?b=1", "version", "", "sharedProps", List.of("errors")));
    }

    @Test
    void recordPropsKeepJacksonNamesAndProps() {
        Form form = new Form("Ada", Inertia.defer(never()));
        Map<String, Object> page = page(Inertia.render("F", form), inertia("GET", "/"));
        assertThat(props(page)).containsEntry("first_name", "Ada").doesNotContainKey("slow");
        assertThat(page).containsEntry("deferredProps", Map.of("default", List.of("slow")));

        Form loaded = new Form("Ada", Inertia.defer(() -> "done"));
        assertThat(props(page(Inertia.render("F", loaded),
                partial("F").with(InertiaHeaders.PARTIAL_DATA, "slow"))))
                .isEqualTo(map("errors", map(), "slow", "done"));
    }

    @Test
    void propInsideListFailsClearly() {
        assertThatThrownBy(() -> page(Inertia.render("F", Map.of("x", List.of(Inertia.lazy(() -> 1)))),
                inertia("GET", "/"))).hasMessageContaining("Inertia props only work");
    }

    @Test
    void partialReloadFiltersBeforeEvaluating() {
        Map<String, Object> props = map("a", (Supplier<Object>) () -> 1, "b", never(),
                "c", Inertia.optional(never()), "d", Inertia.always(() -> "always"));

        assertThat(props(page(Inertia.render("P", props), partial("P").with(InertiaHeaders.PARTIAL_DATA, "a"))))
                .isEqualTo(map("errors", map(), "a", 1, "d", "always"));
        assertThat(props(page(Inertia.render("P", props), partial("P").with(InertiaHeaders.PARTIAL_EXCEPT, "b,c,d"))))
                .isEqualTo(map("errors", map(), "a", 1, "d", "always"));
        assertThat(props(page(Inertia.render("P", props), partial("P")
                .with(InertiaHeaders.PARTIAL_DATA, "a,b").with(InertiaHeaders.PARTIAL_EXCEPT, "b"))))
                .isEqualTo(map("errors", map(), "a", 1, "d", "always"));
    }

    @Test
    void partialReloadOfAnotherComponentIsFullVisit() {
        Map<String, Object> page = page(Inertia.render("Login", Map.of("a", 1, "b", 2)),
                partial("Users").with(InertiaHeaders.PARTIAL_DATA, "a"));
        assertThat(props(page)).containsKeys("a", "b");
    }

    @Test
    void dottedPathsSelectNestedMaps() {
        Map<String, Object> props = map("auth", map("user", "ada", "token", never(), "teams", never()));

        assertThat(props(page(Inertia.render("P", props), partial("P").with(InertiaHeaders.PARTIAL_DATA, "auth.user"))))
                .isEqualTo(map("errors", map(), "auth", map("user", "ada")));
        assertThat(props(page(Inertia.render("P", props),
                partial("P").with(InertiaHeaders.PARTIAL_EXCEPT, "auth.token,auth.teams"))))
                .isEqualTo(map("errors", map(), "auth", map("user", "ada")));
    }

    @Test
    void mapsFromSuppliersAreReturnedWhole() {
        Map<String, Object> props = map("auth", Inertia.lazy(() -> Map.of("user", "ada", "role", "admin")));
        assertThat(props(page(Inertia.render("P", props), partial("P").with(InertiaHeaders.PARTIAL_DATA, "auth.user"))))
                .containsEntry("auth", map("user", "ada", "role", "admin"));
    }

    @Test
    void sharedPropsMergeUnderPagePropsAndUnpackDots() {
        Map<String, Object> page = page(Inertia.render("P", Map.of("title", "page")).with("none", null),
                inertia("GET", "/"),
                request -> Map.of("title", "shared", "auth.user.name", "ada"), request -> null);

        assertThat(props(page)).isEqualTo(map("errors", map(), "title", "page", "none", null,
                "auth", map("user", map("name", "ada"))));
        assertThat((List<?>) page.get("sharedProps")).hasSize(3).satisfies(keys ->
                assertThat(keys.toString()).contains("errors", "title", "auth"));
    }

    @Test
    void deferredGroupsAndNestedDeferred() {
        Map<String, Object> page = page(Inertia.render("P", map("a", Inertia.defer(never()),
                "b", Inertia.defer(never(), "side"), "n", map("c", Inertia.defer(never()), "x", 1))), inertia("GET", "/"));

        assertThat(page).containsEntry("deferredProps", map("default", List.of("a", "n.c"), "side", List.of("b")));
        assertThat(props(page)).isEqualTo(map("errors", map(), "n", map("x", 1)));
    }

    @Test
    void rescuedPropIsOmittedAndReported() {
        Supplier<Object> broken = () -> {
            throw new IllegalStateException("expected by the test");
        };
        Map<String, Object> page = page(Inertia.render("P", map("a", Inertia.defer(broken).rescue(),
                "b", Inertia.defer(() -> 2))), partial("P").with(InertiaHeaders.PARTIAL_DATA, "a,b"));
        assertThat(page).containsEntry("rescuedProps", List.of("a")).doesNotContainKey("deferredProps");
        assertThat(props(page)).isEqualTo(map("errors", map(), "b", 2));

        assertThatThrownBy(() -> page(Inertia.render("P", map("a", Inertia.defer(broken))),
                partial("P").with(InertiaHeaders.PARTIAL_DATA, "a"))).hasMessage("expected by the test");
    }

    @Test
    void mergeMetadata() {
        Map<String, Object> props = map("posts", Inertia.merge(() -> List.of(1)).matchOn("id"),
                "news", Inertia.merge(() -> List.of(1)).prepend(),
                "chat", Inertia.deepMerge(() -> Map.of("data", List.of())).matchOn("data.id"),
                "feed", Inertia.lazy(() -> Map.of("data", List.of())).append("data", "uuid"));
        Map<String, Object> page = page(Inertia.render("P", props), inertia("GET", "/"));

        assertThat(page).containsEntry("mergeProps", List.of("posts", "feed.data"))
                .containsEntry("prependProps", List.of("news"))
                .containsEntry("deepMergeProps", List.of("chat"))
                .containsEntry("matchPropsOn", List.of("posts.id", "chat.data.id", "feed.data.uuid"));
    }

    @Test
    void resetDropsMergeLabel() {
        Map<String, Object> page = page(Inertia.render("P", map("posts", Inertia.merge(() -> List.of(1)).matchOn("id"))),
                partial("P").with(InertiaHeaders.PARTIAL_DATA, "posts").with(InertiaHeaders.RESET, "posts"));
        assertThat(props(page)).containsKey("posts");
        assertThat(page).doesNotContainKeys("mergeProps", "matchPropsOn");
    }

    @Test
    void oncePropIsSkippedWhenRemembered() {
        FakeRequest remembered = inertia("GET", "/").with(InertiaHeaders.EXCEPT_ONCE_PROPS, "all-plans");
        Prop<String> plans = Inertia.once(() -> "v").key("all-plans");
        Map<String, Object> entry = map("all-plans", map("prop", "plans", "expiresAt", null));

        Map<String, Object> first = page(Inertia.render("P", map("plans", plans)), inertia("GET", "/"));
        assertThat(props(first)).containsEntry("plans", "v");
        assertThat(first).containsEntry("onceProps", entry);

        Map<String, Object> second = page(Inertia.render("P",
                map("plans", Inertia.once(never()).key("all-plans"))), remembered);
        assertThat(props(second)).doesNotContainKey("plans");
        assertThat(second).containsEntry("onceProps", entry);

        assertThat(props(page(Inertia.render("P", map("plans", plans.fresh())), remembered))).containsKey("plans");
        assertThat(props(page(Inertia.render("P", map("plans", plans)), partial("P")
                .with(InertiaHeaders.PARTIAL_DATA, "plans")
                .with(InertiaHeaders.EXCEPT_ONCE_PROPS, "all-plans")))).containsKey("plans");
    }

    @Test
    void onceExpiryIsInMilliseconds() {
        Instant at = Instant.ofEpochMilli(1_900_000_000_123L);
        assertThat(page(Inertia.render("P", map("a", Inertia.once(() -> 1).expiresAt(at))), inertia("GET", "/"))
                .get("onceProps")).isEqualTo(map("a", map("prop", "a", "expiresAt", at.toEpochMilli())));
        Map<?, ?> once = (Map<?, ?>) page(Inertia.render("P",
                map("a", Inertia.once(() -> 1).expiresIn(Duration.ofHours(1)))), inertia("GET", "/")).get("onceProps");
        assertThat((Long) ((Map<?, ?>) once.get("a")).get("expiresAt"))
                .isBetween(System.currentTimeMillis() + 3_590_000, System.currentTimeMillis() + 3_600_000);
    }

    @Test
    void deferredOncePropIsNotAnnouncedWhenRemembered() {
        Map<String, Object> props = map("a", Inertia.defer(never()).once());
        assertThat(page(Inertia.render("P", props), inertia("GET", "/"))).containsKeys("deferredProps", "onceProps");
        assertThat(page(Inertia.render("P", props), inertia("GET", "/").with(InertiaHeaders.EXCEPT_ONCE_PROPS, "a")))
                .containsKey("onceProps").doesNotContainKey("deferredProps");
    }

    @Test
    void scrollPropEvaluatesOnceAndDescribesPage() {
        AtomicInteger queries = new AtomicInteger();
        Map<String, Object> props = map("posts", Inertia.scroll(() -> {
            queries.incrementAndGet();
            return ScrollPage.of(List.of("x"), 1, true);
        }));
        Map<String, Object> page = page(Inertia.render("P", props), inertia("GET", "/"));
        assertThat(props(page)).containsEntry("posts", map("data", List.of("x")));
        assertThat(page).containsEntry("mergeProps", List.of("posts.data")).containsEntry("scrollProps",
                map("posts", map("pageName", "page", "previousPage", null, "nextPage", 2, "currentPage", 1, "reset", false)));
        assertThat(queries).hasValue(1);

        assertThat(page(Inertia.render("P", props), partial("P").with(InertiaHeaders.PARTIAL_DATA, "posts")
                .with(InertiaHeaders.INFINITE_SCROLL_MERGE_INTENT, "prepend")))
                .containsEntry("prependProps", List.of("posts.data")).doesNotContainKey("mergeProps");

        Map<String, Object> reset = page(Inertia.render("P", props), partial("P")
                .with(InertiaHeaders.PARTIAL_DATA, "posts").with(InertiaHeaders.RESET, "posts"));
        assertThat(reset).doesNotContainKey("mergeProps");
        assertThat(reset.get("scrollProps").toString()).contains("reset=true");
    }

    @Test
    void pageZeroIsTruthyForTheClient() {
        ScrollMetadata metadata = ScrollPage.of(List.of(), 1, true, "page", 0).metadata();
        assertThat(metadata.previousPage()).isEqualTo("0");
        assertThat(ScrollPage.of(List.of(), 0, true, "page", 0).metadata().previousPage()).isNull();
    }

    @Test
    void liveProps() {
        Map<String, Object> page = page(Inertia.render("P", map("order",
                Inertia.live(() -> 1, "orders.1", Prop.ChannelType.PRIVATE, "OrderUpdated")
                        .throttle(Duration.ofSeconds(5)))), inertia("GET", "/"));
        assertThat(page).containsEntry("liveProps", map("order", map("listeners", List.of(map(
                "channel", map("name", "orders.1", "type", "private"), "events", List.of("OrderUpdated"))),
                "throttle", 5000)));
        assertThatThrownBy(() -> Inertia.merge(() -> 1).listen("c", Prop.ChannelType.PUBLIC, "E"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void liveChannelTypesMatchTheClient() {
        Map<Prop.ChannelType, String> expected = Map.of(
                Prop.ChannelType.PUBLIC, "public", Prop.ChannelType.PRIVATE, "private",
                Prop.ChannelType.PRESENCE, "presence", Prop.ChannelType.ENCRYPTED, "encrypted-private");
        for (Prop.ChannelType type : Prop.ChannelType.values()) {
            Map<String, Object> page = page(Inertia.render("P", map("a", Inertia.live(() -> 1, "c", type, "E"))),
                    inertia("GET", "/"));
            assertThat(page).containsEntry("liveProps", map("a", map("listeners", List.of(map(
                    "channel", map("name", "c", "type", expected.get(type)), "events", List.of("E"))))));
        }
    }

    @Test
    void bigIntegersAreMarkedOnRequest() {
        long unsafe = 9007199254740993L;
        Map<String, Object> props = map("ids", Arrays.asList(unsafe, 9007199254740991L, null));
        Map<String, Object> page = page(Inertia.render("P", props).preserveBigIntegers(true), inertia("GET", "/"));
        assertThat(page).containsEntry("preserveBigIntegers", true);
        assertThat(props(page)).containsEntry("ids",
                Arrays.asList(map("$bigint", "9007199254740993"), 9007199254740991L, null));
    }
}
