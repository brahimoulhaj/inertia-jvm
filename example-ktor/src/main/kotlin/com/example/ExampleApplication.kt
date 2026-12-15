package com.example

import com.azayr.inertia.Inertia
import com.azayr.inertia.ScrollPage
import com.azayr.inertia.ktor.InertiaPlugin
import com.azayr.inertia.ktor.inertia
import com.azayr.inertia.ktor.suspending
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.util.getOrFail
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private const val PAGE_SIZE = 20

@Serializable
data class User(val id: Int, val name: String, val email: String)

@Serializable
data class UserForm(val name: String = "", val email: String = "") {

    fun errors(): Map<String, String> = buildMap {
        if (name.isBlank()) put("name", "must not be blank")
        if ("@" !in email) put("email", "must be a well-formed email address")
    }
}

fun main() {
    embeddedServer(Netty, port = 8080, module = Application::example).start(wait = true)
}

fun Application.example() {
    install(ContentNegotiation) { json() }
    install(Sessions) { inertia() }
    install(InertiaPlugin) {
        share { mapOf("app" to mapOf("name" to "Inertia Ktor")) }
        ssr()
    }
    install(StatusPages) {
        status(HttpStatusCode.NotFound) { call, status ->
            call.respond(Inertia.render("Error", mapOf("status" to status.value)).status(status.value))
        }
    }

    val ids = AtomicInteger(60)
    val users = CopyOnWriteArrayList((1..60).map { User(it, "User $it", "user$it@example.com") })

    routing {
        staticResources("/", "static")

        get("/") {
            call.respond(
                Inertia.render(
                    "Home",
                    mapOf(
                        "time" to Inertia.lazy { LocalTime.now() },
                        "rendered" to Inertia.lazy { LocalTime.now() },
                        "stats" to Inertia.defer(suspending { delay(100); mapOf("users" to users.size) }),
                        "report" to Inertia.defer<String>({ error("The report service is down (on purpose)") }, "report")
                            .rescue(),
                    ),
                ),
            )
        }
        get("/users") {
            val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
            call.respond(
                Inertia.render(
                    "Users",
                    mapOf(
                        "users" to Inertia.scroll {
                            ScrollPage.of(
                                users.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE), page, page * PAGE_SIZE < users.size,
                            )
                        },
                    ),
                ),
            )
        }
        get("/users/new") {
            call.respond(Inertia.render("CreateUser"))
        }
        post("/users") {
            val form = call.receive<UserForm>()
            val errors = form.errors()
            if (errors.isNotEmpty()) {
                return@post call.respond(Inertia.back().errors(errors))
            }
            users.add(0, User(ids.incrementAndGet(), form.name, form.email))
            call.respond(Inertia.redirect("/users").flash("message", "${form.name} was created"))
        }
        delete("/users/{id}") {
            val id = call.parameters.getOrFail<Int>("id")
            users.removeIf { it.id == id }
            call.respond(Inertia.back().flash("message", "User $id was deleted"))
        }
        get("/docs") {
            call.respond(Inertia.location("https://inertiajs.com"))
        }
    }
}
