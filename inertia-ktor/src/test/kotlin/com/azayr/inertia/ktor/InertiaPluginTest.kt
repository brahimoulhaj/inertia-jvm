package com.azayr.inertia.ktor

import com.azayr.inertia.Inertia
import com.azayr.inertia.Prop
import com.azayr.inertia.ScrollPage
import com.azayr.inertia.jackson.JacksonCodec
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.setCookie
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.requestvalidation.RequestValidation
import io.ktor.server.plugins.requestvalidation.ValidationResult
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper

class InertiaPluginTest {

    @Serializable
    data class User(val id: Int, val name: String)

    @Serializable
    data class Dashboard(val title: String, @Contextual val stats: Prop<Int>)

    private fun Application.routes() = routing {
        get("/class") { call.respond(Inertia.render("Dashboard", Dashboard("Hi", Inertia.defer { 42 }))) }
        get("/") { call.respond(Inertia.render("Home", mapOf("user" to User(1, "Ada")))) }
        get("/home") { call.respond(Inertia.render("Home", mapOf("user" to User(1, "Ada")))) }
        get("/props") {
            call.respond(
                Inertia.render(
                    "Props",
                    mapOf(
                        "now" to 1,
                        "stats" to Inertia.defer(suspending { delay(1); 42 }),
                        "posts" to Inertia.scroll { ScrollPage.of(listOf(User(1, "Ada")), 1, true) },
                    ),
                ),
            )
        }
        get("/title") { call.respond(Inertia.render("Home").withViewData("title", "<Users>")) }
        post("/save") { call.respond(Inertia.redirect("/").flash("message", "Saved")) }
        post("/invalid") { call.respond(Inertia.back().error("email", "Taken").error("email", "Too long")) }
        post("/empty") { call.respond(HttpStatusCode.OK) }
        post("/text") { call.respondText("plain") }
        delete("/users") { call.respondRedirect("/") }
        get("/fragment") { call.respondRedirect("/#top") }
        get("/external") { call.respond(Inertia.location("https://example.com")) }
        get("/broken") { error("broken") }
    }

    private fun app(
        configure: InertiaPluginConfig.() -> Unit = {},
        module: Application.() -> Unit = { install(Sessions) { inertia() } },
        test: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
    ) = testApplication {
        application {
            install(InertiaPlugin) {
                vite { enabled = false }
                configure()
            }
            module()
            routes()
        }
        test(createClient { followRedirects = false; install(HttpCookies) })
    }

    private fun HttpRequestBuilder.inertia() = header("X-Inertia", "true")

    private fun HttpRequestBuilder.partial(component: String, only: String) {
        inertia()
        header("X-Inertia-Partial-Component", component)
        header("X-Inertia-Partial-Data", only)
    }

    private suspend fun HttpResponse.page(): JsonObject = Json.parseToJsonElement(bodyAsText()).jsonObject

    private fun JsonObject.props() = getValue("props").jsonObject

    @Test
    fun `full page load embeds the page object`() = app { client ->
        val response = client.get("/home?q=1")
        assertThat(response.headers[HttpHeaders.ContentType]).isEqualTo("text/html; charset=UTF-8")
        assertThat(response.headers.getAll(HttpHeaders.Vary)).containsExactly("X-Inertia")
        assertThat(response.bodyAsText()).contains(
            """<script data-page="app" type="application/json">{"component":"Home",""" +
                """"props":{"errors":{},"user":{"id":1,"name":"Ada"}},"url":"/home?q=1"""",
            """<div id="app"></div>""",
        )
    }

    @Test
    fun `inertia request gets JSON`() = app { client ->
        val response = client.get("/") { inertia() }
        assertThat(response.headers["X-Inertia"]).isEqualTo("true")
        assertThat(response.headers[HttpHeaders.ContentType]).isEqualTo("application/json")
        assertThat(response.headers.getAll(HttpHeaders.Vary)).containsExactly("X-Inertia")
        assertThat(response.page()["component"]).isEqualTo(JsonPrimitive("Home"))
    }

    @Test
    fun `view data is escaped`() = app { client ->
        assertThat(client.get("/title").bodyAsText()).contains("<title>&lt;Users&gt;</title>")
    }

    @Test
    fun `deferred props are evaluated by the partial reload`() = app { client ->
        val page = client.get("/props") { inertia() }.page()
        assertThat(page.props()).doesNotContainKey("stats")
        assertThat(page["deferredProps"].toString()).isEqualTo("""{"default":["stats"]}""")
        assertThat(page.props()["posts"].toString()).isEqualTo("""{"data":[{"id":1,"name":"Ada"}]}""")
        assertThat(page).containsKey("scrollProps")

        val reload = client.get("/props") { partial("Props", "stats") }.page()
        assertThat(reload.props()["stats"]).isEqualTo(JsonPrimitive(42))
        assertThat(reload.props()).doesNotContainKey("now")
    }

    @Test
    fun `props can be a class that declares deferred props`() = app { client ->
        val page = client.get("/class") { inertia() }.page()
        assertThat(page.props().toString()).isEqualTo("""{"errors":{},"title":"Hi"}""")
        assertThat(page["deferredProps"].toString()).isEqualTo("""{"default":["stats"]}""")
        val reload = client.get("/class") { partial("Dashboard", "stats") }.page()
        assertThat(reload.props()["stats"]).isEqualTo(JsonPrimitive(42))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `flash data survives one redirect, whatever the plugin order`(sessionsFirst: Boolean) = testApplication {
        application {
            if (sessionsFirst) install(Sessions) { inertia() }
            install(InertiaPlugin) { vite { enabled = false } }
            if (!sessionsFirst) install(Sessions) { inertia() }
            routes()
        }
        val client = createClient { followRedirects = false; install(HttpCookies) }

        val redirect = client.post("/save") { inertia() }
        assertThat(redirect.status).isEqualTo(HttpStatusCode.Found)
        assertThat(redirect.headers.getAll(HttpHeaders.Location)).containsExactly("/")
        assertThat(client.get("/") { inertia() }.page()["flash"].toString()).isEqualTo("""{"message":"Saved"}""")
        assertThat(client.get("/") { inertia() }.page()).doesNotContainKey("flash")
    }

    @Test
    fun `validation errors reach the previous page`() = app { client ->
        val redirect = client.post("/invalid") {
            inertia()
            header(HttpHeaders.Referrer, "http://localhost/?form=1")
        }
        assertThat(redirect.headers[HttpHeaders.Location]).isEqualTo("/?form=1")
        val errors = client.get("/") { inertia() }.page().props()["errors"]
        assertThat(errors.toString()).isEqualTo("""{"email":"Taken"}""")
    }

    @Test
    fun `validation errors can be sent in full and in a bag`() = app({ allErrors = true }) { client ->
        client.post("/invalid") { inertia() }
        val page = client.get("/") { inertia(); header("X-Inertia-Error-Bag", "signup") }.page()
        val errors = page.props().getValue("errors").jsonObject.getValue("signup").jsonObject
        assertThat(errors.getValue("email").jsonArray.map { it.jsonPrimitive.content })
            .containsExactly("Taken", "Too long")
    }

    @Test
    fun `pages work without a session, and flashing explains what is missing`() = app(
        module = {
            install(StatusPages) {
                exception<IllegalStateException> { call, e -> call.respondText(e.message.orEmpty()) }
            }
        },
    ) { client ->
        assertThat(client.get("/") { inertia() }.status).isEqualTo(HttpStatusCode.OK)
        assertThat(client.post("/save") { inertia() }.bodyAsText()).contains("install(Sessions) { inertia() }")
    }

    @Test
    fun `redirects by other code are adapted`() = app { client ->
        val deleted = client.delete("/users") { inertia() }
        assertThat(deleted.status).isEqualTo(HttpStatusCode.SeeOther)
        assertThat(deleted.headers.getAll(HttpHeaders.Location)).containsExactly("/")
        assertThat(client.delete("/users").status).isEqualTo(HttpStatusCode.Found)

        val fragment = client.get("/fragment") { inertia() }
        assertThat(fragment.status).isEqualTo(HttpStatusCode.Conflict)
        assertThat(fragment.headers["X-Inertia-Redirect"]).isEqualTo("/#top")
    }

    @Test
    fun `external location needs a full visit`() = app { client ->
        val response = client.get("/external") { inertia() }
        assertThat(response.status).isEqualTo(HttpStatusCode.Conflict)
        assertThat(response.headers["X-Inertia-Location"]).isEqualTo("https://example.com")
    }

    @Test
    fun `an empty response goes back and other responses are left alone`() = app { client ->
        assertThat(client.post("/empty") { inertia() }.headers[HttpHeaders.Location]).isEqualTo("/")
        assertThat(client.post("/empty").status).isEqualTo(HttpStatusCode.OK)
        assertThat(client.post("/text") { inertia() }.bodyAsText()).isEqualTo("plain")
    }

    @Test
    fun `stale assets reload the page and keep the flash data`() = app({
        vite { enabled = true; hotFile = java.nio.file.Path.of("no-such-file") }
    }) { client ->
        client.post("/save") { inertia() }
        val stale = client.get("/home?page=2") { inertia(); header("X-Inertia-Version", "old") }
        assertThat(stale.status).isEqualTo(HttpStatusCode.Conflict)
        assertThat(stale.headers["X-Inertia-Location"]).isEqualTo("http://localhost/home?page=2")
        assertThat(stale.headers.getAll(HttpHeaders.Vary)).containsExactly("X-Inertia")

        val html = client.get("/").bodyAsText()
        assertThat(html).contains(""""flash":{"message":"Saved"}""", """<script type="module" src="/assets/""")
        val version = stale.headers["X-Inertia-Version"].orEmpty()
        assertThat(client.get("/") { inertia(); header("X-Inertia-Version", version) }.status)
            .isEqualTo(HttpStatusCode.OK)
    }

    @Test
    fun `props can be shared per call`() = app({
        share { call -> delay(1); mapOf("path" to call.request.path(), "user" to "shared") }
    }) { client ->
        val props = client.get("/") { inertia() }.page().props()
        assertThat(props["path"]).isEqualTo(JsonPrimitive("/"))
        assertThat(props["user"]).isInstanceOf(JsonObject::class.java)
    }

    @Test
    fun `error pages and content negotiation`() = app(
        module = {
            install(ContentNegotiation) { json() }
            install(StatusPages) {
                status(HttpStatusCode.NotFound) { call, status ->
                    call.respond(Inertia.render("Error", mapOf("status" to status.value)).status(404))
                }
                exception<Throwable> { call, _ ->
                    call.respond(Inertia.render("Error", mapOf("status" to 500)).status(500))
                }
            }
        },
    ) { client ->
        val missing = client.get("/missing") { inertia() }
        assertThat(missing.status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(missing.page().props()["status"]).isEqualTo(JsonPrimitive(404))
        assertThat(client.get("/broken") { inertia() }.status).isEqualTo(HttpStatusCode.InternalServerError)
        assertThat(client.get("/") { header(HttpHeaders.Accept, "application/json"); inertia() }.page())
            .containsKey("component")
    }

    @Test
    fun `Jackson can replace kotlinx serialization`() = app({
        json = JacksonCodec(JsonMapper.builder().build())
    }) { client ->
        assertThat(client.get("/") { inertia() }.page().props()["user"].toString())
            .isEqualTo("""{"id":1,"name":"Ada"}""")
        client.post("/save") { inertia() }
        assertThat(client.get("/") { inertia() }.page()["flash"].toString()).isEqualTo("""{"message":"Saved"}""")
    }

    @Test
    fun `root path prefixes redirects and assets`() = testApplication {
        serverConfig { rootPath = "/shop" }
        application {
            install(Sessions) { inertia() }
            install(InertiaPlugin) { vite { hotFile = java.nio.file.Path.of("no-such-file") } }
            routes()
        }
        val client = createClient { followRedirects = false }
        assertThat(client.get("/shop/").bodyAsText()).contains("src=\"/shop/assets/", "\"url\":\"/shop/\"")
        assertThat(client.post("/shop/save").headers[HttpHeaders.Location]).isEqualTo("/shop/")
    }

    @Test
    fun `useHttp gets 422 JSON validation errors`() = app { client ->
        val response = client.post("/invalid") {
            header(HttpHeaders.Accept, "application/json")
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
        assertThat(response.headers[HttpHeaders.ContentType]).startsWith("application/json")
        val body = response.page()
        assertThat(body["message"]?.jsonPrimitive?.content).isEqualTo("Taken")
        assertThat(body["errors"]?.jsonObject?.get("email")?.jsonArray?.map { it.jsonPrimitive.content })
            .containsExactly("Taken", "Too long")
    }

    @Test
    fun `precognition validates and skips side effects`() {
        var saved = 0
        app(
            module = {
                install(Sessions) { inertia() }
                routing {
                    post("/precog") {
                        val errors = buildMap {
                            if (call.shouldValidate("name")) put("name", "required")
                        }
                        if (call.request.queryParameters["invalid"] == "true" && errors.isNotEmpty()) {
                            return@post call.respond(Inertia.back().errors(errors))
                        }
                        if (call.isPrecognition) {
                            return@post call.respond(Inertia.precognition())
                        }
                        saved++
                        call.respond(Inertia.redirect("/"))
                    }
                }
            },
        ) { client ->
            val failed = client.post("/precog?invalid=true") {
                header("Precognition", "true")
                header("Precognition-Validate-Only", "name")
                header(HttpHeaders.Accept, "application/json")
            }
            assertThat(failed.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(failed.headers["Precognition"]).isEqualTo("true")
            assertThat(failed.headers.getAll(HttpHeaders.Vary)).contains("Precognition")
            assertThat(failed.page()["errors"]?.jsonObject?.get("name")?.jsonArray?.map { it.jsonPrimitive.content })
                .containsExactly("required")

            val skipped = client.post("/precog?invalid=true") {
                header("Precognition", "true")
                header("Precognition-Validate-Only", "email")
                header(HttpHeaders.Accept, "application/json")
            }
            assertThat(skipped.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(skipped.headers["Precognition"]).isEqualTo("true")
            assertThat(skipped.headers["Precognition-Success"]).isEqualTo("true")

            val passed = client.post("/precog") {
                header("Precognition", "true")
                header(HttpHeaders.Accept, "application/json")
            }
            assertThat(passed.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(passed.headers["Precognition"]).isEqualTo("true")
            assertThat(passed.headers["Precognition-Success"]).isEqualTo("true")
            assertThat(saved).isEqualTo(0)

            val submitted = client.post("/precog") { inertia() }
            assertThat(submitted.status).isEqualTo(HttpStatusCode.Found)
            assertThat(saved).isEqualTo(1)
        }
    }

    @Test
    fun `test helpers assert page, reload and load deferred props`() = app { client ->
        client.get("/props") { inertia() }.assertInertia(client) {
            component("Props")
            url("/props")
            prop("now", 1)
            missingProp("stats")
            deferred("default", "stats")
            noErrors()
            loadDeferredProps {
                prop("stats", 42)
                missingProp("now")
            }
            reloadOnly("now") {
                prop("now", 1)
                missingProp("stats")
            }
            reload {
                component("Props")
                prop("now", 1)
            }
        }
    }

    @Test
    fun `custom version, rootId, urlResolver, hidden shared keys and page check`() = app({
        rootId = "ktor-root"
        version = { "release-9" }
        exposeSharedPropKeys = false
        urlResolver = { call -> "/v2${call.request.path()}" }
        pages { exists = { it == "Home" } }
        share { mapOf("app" to "Acme") }
    }) { client ->
        val html = client.get("/home")
        assertThat(html.bodyAsText()).contains("""data-page="ktor-root"""", """<div id="ktor-root"></div>""")
        html.assertInertia {
            component("Home")
            url("/v2/home")
            assertThat(json["version"]?.jsonPrimitive?.content).isEqualTo("release-9")
            assertThat(json).doesNotContainKey("sharedProps")
        }

        val stale = client.get("/home") { inertia(version = "old") }
        assertThat(stale.status).isEqualTo(HttpStatusCode.Conflict)
        assertThat(stale.headers["X-Inertia-Version"]).isEqualTo("release-9")
    }

    @Test
    fun `route-scoped encryptHistory encrypts only the group`() = app(
        module = {
            install(Sessions) { inertia() }
            routing {
                encryptHistory {
                    get("/billing") { call.respond(Inertia.render("Billing")) }
                    get("/billing/plain") { call.respond(Inertia.render("Plain").encryptHistory(false)) }
                }
            }
        },
    ) { client ->
        client.get("/billing") { inertia() }.assertInertia {
            assertThat(json["encryptHistory"]?.jsonPrimitive?.content).isEqualTo("true")
        }
        client.get("/billing/plain") { inertia() }.assertInertia {
            assertThat(json).doesNotContainKey("encryptHistory")
        }
        client.get("/home") { inertia() }.assertInertia {
            assertThat(json).doesNotContainKey("encryptHistory")
        }
    }

    @Test
    fun `csrf cookie protects unsafe methods`() = app({
        csrf { except { it.request.path() == "/webhook" } }
    }, module = {
        install(Sessions) { inertia() }
        routing {
            post("/webhook") { call.respond(HttpStatusCode.OK) }
        }
    }) { client ->
        val first = client.get("/home") { inertia() }
        val token = first.setCookie().first { it.name == "XSRF-TOKEN" }.value
        assertThat(token).isNotBlank()

        // Missing or wrong header is rejected with 403
        assertThat(client.post("/save") { inertia() }.status).isEqualTo(HttpStatusCode.Forbidden)
        assertThat(client.post("/save") { inertia(); header("X-XSRF-TOKEN", "wrong") }.status)
            .isEqualTo(HttpStatusCode.Forbidden)

        // Matching header succeeds
        assertThat(client.post("/save") { inertia(); header("X-XSRF-TOKEN", token) }.status)
            .isEqualTo(HttpStatusCode.Found)

        // Excluded route skips CSRF
        assertThat(client.post("/webhook").status).isEqualTo(HttpStatusCode.OK)
    }

    @Serializable
    data class SignupForm(val email: String, val name: String)

    @Test
    fun `RequestValidation errors are handled automatically for Inertia, useHttp and Precognition`() = app(
        module = {
            install(Sessions) { inertia() }
            install(ContentNegotiation) { json() }
            install(RequestValidation) {
                validate<SignupForm> { form ->
                    val errors = buildList {
                        if ("@" !in form.email) add("email: Invalid email")
                        if (form.name.isBlank()) add("name: Required")
                    }
                    if (errors.isEmpty()) ValidationResult.Valid else ValidationResult.Invalid(errors)
                }
            }
            routing {
                post("/signup") {
                    call.receive<SignupForm>()
                    call.respond(Inertia.redirect("/home"))
                }
            }
        },
    ) { client ->
        // Inertia visit -> 302 back with session errors
        val redirect = client.post("/signup") {
            inertia()
            header(HttpHeaders.Referrer, "http://localhost/signup")
            contentType(ContentType.Application.Json)
            setBody("""{"email":"bad","name":""}""")
        }
        assertThat(redirect.status).isEqualTo(HttpStatusCode.Found)
        client.get("/home") { inertia() }.assertInertia {
            error("email", "Invalid email")
            error("name", "Required")
        }

        // useHttp -> 422 JSON
        val http422 = client.post("/signup") {
            header(HttpHeaders.Accept, "application/json")
            contentType(ContentType.Application.Json)
            setBody("""{"email":"bad","name":""}""")
        }
        assertThat(http422.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
        assertThat(http422.page()["errors"]?.jsonObject?.keys).containsExactlyInAnyOrder("email", "name")

        // Precognition -> filtered 422
        val precog = client.post("/signup") {
            precognition("email")
            contentType(ContentType.Application.Json)
            setBody("""{"email":"bad","name":""}""")
        }
        assertThat(precog.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
        assertThat(precog.headers["Precognition"]).isEqualTo("true")
        assertThat(precog.page()["errors"]?.jsonObject?.keys).containsExactly("email")
    }

    @Test
    fun `devtools records entries and exposes Read API`() = app({
        devtools()
    }) { client ->
        val html = client.get("/home")
        val id = html.headers["X-Inertia-Devtools-Id"]
        assertThat(id).isNotBlank()
        assertThat(html.headers["X-Inertia-Devtools-Parent-Out"]).isEqualTo(id)
        assertThat(html.bodyAsText()).contains("""<script data-inertia-devtools-id type="application/json">"$id"</script>""")

        val entry = client.get("/_inertia/devtools/entries/$id")
        assertThat(entry.status).isEqualTo(HttpStatusCode.OK)
        val meta = entry.page()["__meta"]!!.jsonObject
        assertThat(meta["component"]?.jsonPrimitive?.content).isEqualTo("Home")
        assertThat(meta["requestType"]?.jsonPrimitive?.content).isEqualTo("initial")

        val list = client.get("/_inertia/devtools/entries")
        assertThat(list.status).isEqualTo(HttpStatusCode.OK)
        assertThat(Json.parseToJsonElement(list.bodyAsText()).jsonArray).hasSize(1)
    }
}
