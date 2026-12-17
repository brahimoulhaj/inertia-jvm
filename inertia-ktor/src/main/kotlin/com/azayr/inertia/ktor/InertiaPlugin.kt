package com.azayr.inertia.ktor

import com.azayr.inertia.Inertia
import com.azayr.inertia.InertiaHeaders
import com.azayr.inertia.InertiaReply
import com.azayr.inertia.InertiaResult
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.ApplicationPlugin
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.Hook
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.MonitoringEvent
import io.ktor.server.response.ApplicationSendPipeline
import io.ktor.server.response.respond
import io.ktor.util.pipeline.PipelinePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.function.Supplier

/**
 * Serves Inertia pages. Respond with the results of [Inertia]:
 *
 * ```
 * install(InertiaPlugin)
 *
 * routing {
 *     get("/users") {
 *         call.respond(Inertia.render("Users/Index", mapOf("users" to users.all())))
 *     }
 * }
 * ```
 *
 * Redirects made with `call.respondRedirect` are adapted to the protocol too, and an Inertia request
 * answered with an empty `200 OK` goes back to the previous page.
 */
public val InertiaPlugin: ApplicationPlugin<InertiaPluginConfig> =
    createApplicationPlugin("Inertia", ::InertiaPluginConfig) {
        val json = pluginConfig.json
        val engine = pluginConfig.engine(application.environment.classLoader)

        pluginConfig.ssrProcess()?.let { process ->
            process.start()
            on(MonitoringEvent(ApplicationStopping)) { process.close() }
        }
        pluginConfig.ssrCloseable()?.let { closeable ->
            on(MonitoringEvent(ApplicationStopping)) { closeable.close() }
        }

        onCall { call ->
            call.response.headers.append(HttpHeaders.Vary, InertiaHeaders.INERTIA)
            engine.intercept(KtorInertiaRequest(call, json)).orElse(null)?.let { reply ->
                call.respond(call.write(reply))
            }
        }

        on(BeforeSessionsAreSent) { call, message ->
            val request = KtorInertiaRequest(call, json)
            if (message is InertiaResult) {
                // Evaluates props and calls the SSR server, both of which may block
                return@on call.write(withContext(Dispatchers.IO) { engine.respond(message, request) })
            }
            if (!request.isInertia) {
                return@on null
            }
            val status = message as? HttpStatusCode
                ?: (message as? OutgoingContent)?.status
                ?: return@on null
            val location = call.response.headers[HttpHeaders.Location]
            when {
                status.value in 300..399 && location != null -> {
                    val reply = engine.redirect(request, status.value, location)
                    if (reply.status() == status.value) null else call.write(reply)
                }
                message == HttpStatusCode.OK -> call.write(engine.respond(Inertia.back(), request))
                else -> null
            }
        }
    }

/**
 * Lets a prop call suspending functions: `Inertia.defer(suspending { stats.compute() })`.
 * The block runs on a thread for blocking work, while the response is rendered.
 */
public fun <T> suspending(block: suspend () -> T): Supplier<T> = Supplier { runBlocking { block() } }

/** Whether the client is asking for Precognition live validation (`Precognition: true`). */
public val ApplicationCall.isPrecognition: Boolean
    get() = "true".equals(request.headers[InertiaHeaders.PRECOGNITION], ignoreCase = true)

/** Field names listed in `Precognition-Validate-Only`, or empty when all fields should be validated. */
public val ApplicationCall.precognitionFields: List<String>
    get() = request.headers[InertiaHeaders.PRECOGNITION_VALIDATE_ONLY]
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?: emptyList()

/**
 * Whether [field] should be validated for this call. Always `true` outside Precognition or when
 * `Precognition-Validate-Only` is absent. Supports dot paths and `*` wildcards.
 */
public fun ApplicationCall.shouldValidate(field: String): Boolean =
    KtorInertiaRequest(this, KotlinxCodec()).shouldValidate(field)

/** Writes the headers, and returns the content to send. */
private fun ApplicationCall.write(reply: InertiaReply): OutgoingContent {
    var contentType: ContentType? = null
    reply.headers().forEach { (name, value) ->
        when {
            name == HttpHeaders.ContentType -> contentType = ContentType.parse(value)
            name == HttpHeaders.Vary -> {
                val existing = response.headers.values(HttpHeaders.Vary).joinToString(",").lowercase()
                value.split(',').map { it.trim() }
                    .filter { it.isNotEmpty() && it.lowercase() !in existing }
                    .forEach { response.headers.append(HttpHeaders.Vary, it) }
            }
            // A redirect being adapted may have already set its Location
            name !in response.headers -> response.headers.append(name, value)
        }
    }
    return ByteArrayContent(
        reply.body().toByteArray(), contentType, HttpStatusCode.fromValue(reply.status()),
    )
}

/**
 * Replaces a response before the Sessions plugin writes the session, whatever the order the plugins
 * are installed in. Rendering a page consumes flash data, and a redirect stores it.
 */
private object BeforeSessionsAreSent : Hook<suspend (ApplicationCall, Any) -> OutgoingContent?> {

    override fun install(
        pipeline: ApplicationCallPipeline,
        handler: suspend (ApplicationCall, Any) -> OutgoingContent?,
    ) {
        val phase = PipelinePhase("Inertia")
        pipeline.sendPipeline.insertPhaseBefore(ApplicationSendPipeline.Before, phase)
        pipeline.sendPipeline.intercept(phase) { message ->
            handler(context, message)?.let { subject = it }
        }
    }
}
