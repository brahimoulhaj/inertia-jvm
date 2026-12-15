package com.azayr.inertia.ktor

import com.azayr.inertia.InertiaSession
import com.azayr.inertia.JsonCodec
import io.ktor.server.application.ApplicationCall
import io.ktor.server.sessions.CookieIdSessionBuilder
import io.ktor.server.sessions.SessionStorage
import io.ktor.server.sessions.SessionStorageMemory
import io.ktor.server.sessions.SessionsConfig
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.serialization.Serializable

/** Session data that a redirect carries to the next page: validation errors and flash data, as JSON. */
@Serializable
public data class InertiaFlash(val values: Map<String, String>)

/**
 * Registers the session that validation errors and flash data need to survive a redirect:
 *
 * ```
 * install(Sessions) {
 *     inertia()
 * }
 * ```
 *
 * @param storage where the data waits for the next request. The default only suits a single
 *                server; use a shared storage when several serve the application.
 */
public fun SessionsConfig.inertia(
    storage: SessionStorage = SessionStorageMemory(),
    name: String = "inertia_session",
    configure: CookieIdSessionBuilder<InertiaFlash>.() -> Unit = {},
) {
    cookie<InertiaFlash>(name, storage) {
        cookie.extensions["SameSite"] = "lax"
        configure()
    }
}

internal class KtorInertiaSession(private val call: ApplicationCall, private val json: JsonCodec) : InertiaSession {

    override fun get(key: String): Any? = values()[key]?.let(json::read)

    override fun put(key: String, value: Any?) {
        check(registered()) {
            "Validation errors and flash data need a session to survive a redirect. " +
                "Add: install(Sessions) { inertia() }"
        }
        call.sessions.set(InertiaFlash(values() + (key to json.write(value))))
    }

    override fun remove(key: String) {
        val values = values()
        if (key !in values) {
            return
        }
        val remaining = values - key
        if (remaining.isEmpty()) {
            call.sessions.clear<InertiaFlash>()
        } else {
            call.sessions.set(InertiaFlash(remaining))
        }
    }

    private fun values(): Map<String, String> =
        if (registered()) call.sessions.get<InertiaFlash>()?.values.orEmpty() else emptyMap()

    /** Sessions are optional: an application that never flashes anything does not need the plugin. */
    private fun registered(): Boolean = try {
        call.sessions.findName(InertiaFlash::class)
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
