package com.azayr.inertia.ktor

import com.azayr.inertia.InertiaRequest
import com.azayr.inertia.InertiaSession
import com.azayr.inertia.JsonCodec
import io.ktor.http.URLProtocol
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.uri

internal class KtorInertiaRequest(private val call: ApplicationCall, json: JsonCodec) : InertiaRequest {

    private val session = KtorInertiaSession(call, json)

    override fun method(): String = call.request.httpMethod.value

    override fun header(name: String): String? = call.request.headers[name]

    override fun url(): String = call.request.uri

    override fun fullUrl(): String {
        val origin = call.request.origin
        val port = when (origin.serverPort) {
            URLProtocol.createOrDefault(origin.scheme).defaultPort -> ""
            else -> ":${origin.serverPort}"
        }
        return "${origin.scheme}://${origin.serverHost}$port${origin.uri}"
    }

    override fun contextPath(): String =
        call.application.rootPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }

    override fun session(): InertiaSession = session

    override fun headers(): Map<String, String> = buildMap {
        call.request.headers.forEach { name, values ->
            values.firstOrNull()?.let { put(name.lowercase(), it) }
        }
    }

    override fun routeUri(): String = call.request.path()

    override fun <T : Any> unwrap(type: Class<T>): T? = if (type.isInstance(call)) type.cast(call) else null
}
