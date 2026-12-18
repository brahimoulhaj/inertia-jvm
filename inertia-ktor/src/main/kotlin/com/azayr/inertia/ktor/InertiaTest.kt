package com.azayr.inertia.ktor

import com.azayr.inertia.InertiaHeaders
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val SCRIPT_REGEX = Regex("""<script data-page="[^"]+"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
private val TEST_CODEC = KotlinxCodec()

/** Adds Inertia visit headers to a Ktor test client request. */
public fun HttpRequestBuilder.inertia(version: String = "") {
    header(InertiaHeaders.INERTIA, "true")
    header(InertiaHeaders.VERSION, version)
    header("X-Requested-With", "XMLHttpRequest")
}

/** Adds partial reload headers for [component] and [props]. */
public fun HttpRequestBuilder.partialReload(component: String, vararg props: String, version: String = "") {
    inertia(version)
    header(InertiaHeaders.PARTIAL_COMPONENT, component)
    header(InertiaHeaders.PARTIAL_DATA, props.joinToString(","))
}

/** Adds Precognition live-validation headers, optionally limited to [fields]. */
public fun HttpRequestBuilder.precognition(vararg fields: String) {
    header(InertiaHeaders.PRECOGNITION, "true")
    header(HttpHeaders.Accept, "application/json")
    if (fields.isNotEmpty()) {
        header(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY, fields.joinToString(","))
    }
}

/**
 * Parses an HTML or JSON Inertia response and runs assertions on it. Pass [client] to enable
 * [InertiaPageAssert.reload], [InertiaPageAssert.reloadOnly], [InertiaPageAssert.reloadExcept],
 * and [InertiaPageAssert.loadDeferredProps].
 */
public suspend fun HttpResponse.assertInertia(
    client: HttpClient? = null,
    block: suspend InertiaPageAssert.() -> Unit = {},
): InertiaPageAssert {
    val body = bodyAsText()
    val raw = if ("true".equals(headers[InertiaHeaders.INERTIA], ignoreCase = true)) {
        body
    } else {
        SCRIPT_REGEX.find(body)?.groupValues?.get(1)
            ?: throw AssertionError("Not an Inertia page: HTTP ${status.value} $body")
    }
    val page = Json.parseToJsonElement(raw).jsonObject
    val reloader: (suspend (List<String>, List<String>) -> InertiaPageAssert)? = client?.let { http ->
        { only, except ->
            val url = page["url"]?.jsonPrimitive?.content ?: "/"
            val component = page["component"]?.jsonPrimitive?.content ?: ""
            val version = page["version"]?.jsonPrimitive?.content ?: ""
            val reloaded = http.get(url) {
                inertia(version)
                if (only.isNotEmpty()) {
                    header(InertiaHeaders.PARTIAL_COMPONENT, component)
                    header(InertiaHeaders.PARTIAL_DATA, only.joinToString(","))
                }
                if (except.isNotEmpty()) {
                    header(InertiaHeaders.PARTIAL_COMPONENT, component)
                    header(InertiaHeaders.PARTIAL_EXCEPT, except.joinToString(","))
                }
            }
            reloaded.assertInertia(http)
        }
    }
    return InertiaPageAssert(page, reloader).apply { block() }
}

/** Assertions about a parsed Inertia page object in Ktor tests. */
public class InertiaPageAssert internal constructor(
    public val json: JsonObject,
    private val reloader: (suspend (List<String>, List<String>) -> InertiaPageAssert)?,
) {

    public fun component(expected: String): InertiaPageAssert =
        equal("component", json["component"], expected)

    public fun url(expected: String): InertiaPageAssert =
        equal("url", json["url"], expected)

    public fun prop(path: String, expected: Any?): InertiaPageAssert =
        equal("prop '$path'", find(path), expected)

    public fun hasProp(path: String): InertiaPageAssert {
        check(find(path) != null, "Expected prop '$path' in ${json["props"]}")
        return this
    }

    public fun missingProp(path: String): InertiaPageAssert {
        val found = find(path)
        check(found == null, "Unexpected prop '$path': $found")
        return this
    }

    public fun count(path: String, expected: Int): InertiaPageAssert {
        val size = when (val found = find(path)) {
            is JsonArray -> found.size
            is JsonObject -> found.size
            else -> -1
        }
        check(size == expected, "Expected size of prop '$path' to be $expected but was $size")
        return this
    }

    public fun error(field: String, message: String): InertiaPageAssert =
        equal("error '$field'", find("errors.$field"), message)

    public fun noErrors(): InertiaPageAssert {
        val errors = find("errors") as? JsonObject
        check(errors != null && errors.isEmpty(), "Unexpected errors: $errors")
        return this
    }

    public fun flash(key: String, expected: Any?): InertiaPageAssert {
        val flash = json["flash"] as? JsonObject
        return equal("flash '$key'", flash?.get(key), expected)
    }

    public fun deferred(group: String, vararg props: String): InertiaPageAssert {
        val actual = (json["deferredProps"] as? JsonObject)
            ?.get(group)?.jsonArray?.map { it.jsonPrimitive.content }?.toSortedSet()
            ?: sortedSetOf()
        check(actual == props.toSortedSet(), "Deferred props of group '$group' are $actual")
        return this
    }

    public suspend fun reload(block: suspend InertiaPageAssert.() -> Unit): InertiaPageAssert {
        requireReloader()(emptyList(), emptyList()).block()
        return this
    }

    public suspend fun reloadOnly(
        vararg props: String,
        block: suspend InertiaPageAssert.() -> Unit,
    ): InertiaPageAssert {
        check(props.isNotEmpty(), "Specify at least one prop to reload")
        requireReloader()(props.toList(), emptyList()).block()
        return this
    }

    public suspend fun reloadExcept(
        vararg props: String,
        block: suspend InertiaPageAssert.() -> Unit,
    ): InertiaPageAssert {
        check(props.isNotEmpty(), "Specify at least one prop to exclude")
        requireReloader()(emptyList(), props.toList()).block()
        return this
    }

    public suspend fun loadDeferredProps(
        group: String? = null,
        block: suspend InertiaPageAssert.() -> Unit,
    ): InertiaPageAssert {
        val groups = json["deferredProps"] as? JsonObject
        val props = if (group != null) {
            groups?.get(group)?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        } else {
            groups?.values?.flatMap { it.jsonArray.map { p -> p.jsonPrimitive.content } }.orEmpty()
        }
        check(props.isNotEmpty(), "No deferred props found${group?.let { " in group '$it'" } ?: ""}")
        requireReloader()(props, emptyList()).block()
        return this
    }

    private fun requireReloader(): suspend (List<String>, List<String>) -> InertiaPageAssert =
        reloader ?: throw IllegalStateException("Reloading requires HttpClient; call response.assertInertia(client) { ... }")

    private fun find(path: String): JsonElement? {
        var current: JsonElement = json["props"] ?: return null
        for (segment in path.split('.')) {
            current = when {
                current is JsonObject -> current[segment] ?: return null
                current is JsonArray && segment.all(Char::isDigit) -> current.getOrNull(segment.toInt()) ?: return null
                else -> return null
            }
        }
        return current
    }

    private fun equal(what: String, actual: JsonElement?, expected: Any?): InertiaPageAssert {
        if (actual == null) {
            throw AssertionError("Expected $what to be $expected but was missing")
        }
        val wanted = Json.parseToJsonElement(TEST_CODEC.write(expected))
        check(wanted == actual, "Expected $what to be $wanted but was $actual")
        return this
    }

    private fun check(condition: Boolean, message: String) {
        if (!condition) {
            throw AssertionError(message)
        }
    }
}
