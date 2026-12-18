package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaRequest;
import com.azayr.inertia.vite.AssetProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.azayr.inertia.spring.test.InertiaMockMvc.flash;
import static com.azayr.inertia.spring.test.InertiaMockMvc.inertia;
import static com.azayr.inertia.spring.test.InertiaMockMvc.noFlash;
import static com.azayr.inertia.spring.test.InertiaMockMvc.page;
import static com.azayr.inertia.spring.test.InertiaMockMvc.partialReload;
import static com.azayr.inertia.spring.test.InertiaMockMvc.precognition;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InertiaStarterTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    AssetProvider assets;

    @Autowired
    TestApplication.Pages pages;

    private MockHttpServletRequestBuilder visit(MockHttpServletRequestBuilder request) {
        return request.with(inertia(assets.version())).header("Referer", "http://localhost/form")
                .header("X-XSRF-TOKEN", "t").cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t"));
    }

    private static MockHttpServletRequestBuilder json(String uri, String body) {
        return post(uri).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void firstLoadIsHtml() throws Exception {
        mvc.perform(get("/page")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<title>T</title><script type=\"module\" src=\"/assets/main-1.js\"></script>")))
                .andExpect(page(p -> p.component("Page").url("/page").prop("n", 5).prop("method", "GET")
                        .missingProp("slow").deferred("default", "slow").noErrors()));
    }

    @Test
    void visitIsJson() throws Exception {
        mvc.perform(visit(get("/page?x=1"))).andExpect(header().string("X-Inertia", "true"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("X-Inertia")))
                .andExpect(page(p -> p.url("/page?x=1")));
        mvc.perform(get("/page").with(inertia("stale"))).andExpect(status().isConflict())
                .andExpect(header().string("X-Inertia-Location", "http://localhost/page"));
    }

    @Test
    void assertionsFail() throws Exception {
        MvcResult result = mvc.perform(get("/page")).andReturn();
        assertThatThrownBy(() -> page(p -> p.prop("n", 6)).match(result)).isInstanceOf(AssertionError.class)
                .hasMessage("Expected prop 'n' to be 6 but was 5");
        assertThatThrownBy(() -> page(p -> p.missingProp("n")).match(result)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> page(p -> p.deferred("default", "x")).match(result)).isInstanceOf(AssertionError.class);
    }

    @Test
    void restControllersWork() throws Exception {
        mvc.perform(get("/rest-page")).andExpect(page(p -> p.component("Rest")));
        mvc.perform(get("/rest-json")).andExpect(content().json("{\"plain\":\"json\"}"));
        mvc.perform(visit(delete("/void"))).andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "/form"));
    }

    @Test
    void async() throws Exception {
        MvcResult started = mvc.perform(visit(get("/async"))).andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(started)).andExpect(page(p -> p.component("Async")));
    }

    @Test
    void errorPagesKeepStatusAndSharedProps() throws Exception {
        mvc.perform(visit(delete("/missing"))).andExpect(status().isNotFound())
                .andExpect(page(p -> p.component("Error").prop("method", "DELETE")));
        mvc.perform(get("/no/such/page")).andExpect(status().isNotFound())
                .andExpect(page(p -> p.component("Error").url("/no/such/page")));
    }

    @Test
    void invalidInputGoesBackWithErrors() throws Exception {
        for (String uri : new String[]{"/valid", "/manual"}) {
            MockHttpSession session = new MockHttpSession();
            mvc.perform(visit(json(uri, "{\"title\":\"\",\"items\":[{\"name\":\"a\"},{\"name\":\"\"}]}")).session(session))
                    .andExpect(status().isFound()).andExpect(header().string("Location", "/form"));
            mvc.perform(visit(get("/page")).session(session))
                    .andExpect(page(p -> p.error("title", "required").error("items.1.name", "required")));
            mvc.perform(visit(get("/page")).session(session)).andExpect(page(p -> p.noErrors()));
        }
        MockHttpSession session = new MockHttpSession();
        mvc.perform(visit(post("/param").param("amount", "1")).session(session)).andExpect(status().isFound());
        mvc.perform(visit(get("/page")).session(session)).andExpect(page(p -> p.error("amount", "too small")));
    }

    @Test
    void otherClientsGetBadRequest() throws Exception {
        mvc.perform(json("/valid", "{\"title\":\"\"}").header("X-XSRF-TOKEN", "t")
                .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t"))).andExpect(status().isBadRequest());
    }

    @Test
    void useHttpGets422JsonValidationErrors() throws Exception {
        for (String uri : new String[]{"/valid", "/manual"}) {
            mvc.perform(json(uri, "{\"title\":\"\",\"items\":[{\"name\":\"a\"},{\"name\":\"\"}]}")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-XSRF-TOKEN", "t")
                            .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                    .andExpect(status().is(422))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("""
                            {"message":"required","errors":{"title":["required"],"items.1.name":["required"]}}"""));
        }

        // Manual fail() in a @RestController returning a DTO
        mvc.perform(json("/api/items", "{\"title\":\"taken\"}")
                        .accept(MediaType.APPLICATION_JSON)
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().is(422))
                .andExpect(content().json("{\"message\":\"already taken\",\"errors\":{\"title\":[\"already taken\"]}}"));

        // Valid useHttp request reaches the controller normally
        mvc.perform(json("/api/items", "{\"title\":\"ok\"}")
                        .accept(MediaType.APPLICATION_JSON)
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"title\":\"ok\"}"));
    }

    @Test
    void precognitionLiveValidation() throws Exception {
        int before = pages.saved.get();

        // @Valid fails on requested field -> 422 with Precognition header, only requested field
        mvc.perform(json("/precog", "{\"title\":\"\",\"items\":[{\"name\":\"\"}]}")
                        .with(precognition("title"))
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().is(422))
                .andExpect(header().string("Precognition", "true"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("Precognition")))
                .andExpect(content().json("{\"message\":\"required\",\"errors\":{\"title\":[\"required\"]}}"));

        // @Valid fails only on untouched field -> 204 Precognition-Success: true
        mvc.perform(json("/precog", "{\"title\":\"ok\",\"items\":[{\"name\":\"\"}]}")
                        .with(precognition("title"))
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Precognition", "true"))
                .andExpect(header().string("Precognition-Success", "true"));

        // Custom check in controller fails -> 422 with Precognition header
        mvc.perform(json("/precog", "{\"title\":\"taken\"}")
                        .with(precognition("title"))
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().is(422))
                .andExpect(header().string("Precognition", "true"))
                .andExpect(content().json("{\"message\":\"already taken\",\"errors\":{\"title\":[\"already taken\"]}}"));

        // Valid input -> precognition.finish() returns 204 without running side effects
        mvc.perform(json("/precog", "{\"title\":\"ok\"}")
                        .with(precognition())
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Precognition", "true"))
                .andExpect(header().string("Precognition-Success", "true"));
        assertThat(pages.saved.get()).isEqualTo(before);

        // Normal Inertia submission runs side effects
        mvc.perform(visit(json("/precog", "{\"title\":\"ok\"}")))
                .andExpect(status().isFound());
        assertThat(pages.saved.get()).isEqualTo(before + 1);

        // Pure @Valid controller (no Precognition parameter) automatically short-circuits with 204
        int validBefore = pages.validSaved.get();
        mvc.perform(json("/valid", "{\"title\":\"ok\"}")
                        .with(precognition())
                        .header("X-XSRF-TOKEN", "t")
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Precognition", "true"))
                .andExpect(header().string("Precognition-Success", "true"));
        assertThat(pages.validSaved.get()).isEqualTo(validBefore);
    }

    @Test
    void flashData() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(visit(json("/valid", "{\"title\":\"x\"}")).session(session))
                .andExpect(status().isFound())
                .andExpect(flash("toast", "saved"));
        mvc.perform(visit(get("/page")).session(session))
                .andExpect(flash("toast", "saved"))
                .andExpect(page(p -> p.flash("toast", "saved")));
        mvc.perform(visit(get("/page")).session(session))
                .andExpect(noFlash());
        mvc.perform(visit(json("/manual", "{\"title\":\"x\"}")))
                .andExpect(status().isFound())
                .andExpect(noFlash());
    }

    @Test
    void reloadAndDeferredPropsFromAssertion() throws Exception {
        MvcResult initial = mvc.perform(visit(get("/page"))).andReturn();
        page(mvc, initial)
                .component("Page")
                .prop("n", 5)
                .missingProp("slow")
                .deferred("default", "slow")
                .loadDeferredProps(deferred -> deferred.prop("slow", 1).missingProp("n"))
                .loadDeferredProps("default", deferred -> deferred.prop("slow", 1).missingProp("n"))
                .reloadOnly(java.util.List.of("n"), reloaded -> reloaded.prop("n", 5).missingProp("slow"))
                .reloadExcept(java.util.List.of("n"), reloaded -> reloaded.missingProp("n").prop("slow", 1))
                .reload(reloaded -> reloaded.component("Page").prop("n", 5).missingProp("slow"));
    }

    @Test
    void encryptHistoryAnnotationOnControllerAndMethod() throws Exception {
        mvc.perform(visit(get("/secret")))
                .andExpect(page(p -> assertThat(p.json().path("encryptHistory").asBoolean()).isTrue()));
        mvc.perform(visit(get("/secret/public")))
                .andExpect(page(p -> assertThat(p.json().has("encryptHistory")).isFalse()));
    }

    @Test
    void springRedirectsAreAdapted() throws Exception {
        mvc.perform(visit(put("/view-name"))).andExpect(status().isSeeOther());
        mvc.perform(visit(put("/admin"))).andExpect(status().isSeeOther())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/login")));
    }

    @Test
    void springDataPages() throws Exception {
        mvc.perform(get("/page").with(partialReload("Page", "slow")).header("ignored", ""))
                .andExpect(status().isConflict());
        mvc.perform(visit(get("/scroll"))).andExpect(page(p -> {
            p.prop("posts.data", new String[]{"b"});
            assertThat(p.json().path("scrollProps").path("posts").toString()).isEqualTo(
                    "{\"pageName\":\"page\",\"previousPage\":\"0\",\"nextPage\":2,\"currentPage\":1,\"reset\":false}");
        }));
    }

    @Test
    void requestUnwraps() {
        var servletRequest = new org.springframework.mock.web.MockHttpServletRequest();
        InertiaRequest request = new com.azayr.inertia.servlet.ServletInertiaRequest(servletRequest);
        assertThat(request.unwrap(org.springframework.mock.web.MockHttpServletRequest.class)).isSameAs(servletRequest);
        assertThat(request.unwrap(String.class)).isNull();
    }
}
