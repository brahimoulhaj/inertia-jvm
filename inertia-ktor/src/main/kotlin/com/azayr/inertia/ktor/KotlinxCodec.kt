package com.azayr.inertia.ktor

import com.azayr.inertia.JsonCodec
import com.azayr.inertia.Prop
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializerOrNull
import java.time.temporal.Temporal
import java.util.UUID

/**
 * [JsonCodec] for kotlinx.serialization. Maps, collections, arrays and primitives may be nested
 * freely. Other values must be `@Serializable` or have a contextual serializer in [json].
 * `java.time` values and UUIDs without a serializer are written as strings.
 */
public class KotlinxCodec(private val json: Json = Json { encodeDefaults = true }) : JsonCodec {

    override fun write(value: Any?): String = json.encodeToString(JsonElement.serializer(), encode(value))

    override fun read(json: String): Any? = decode(this.json.parseToJsonElement(json))

    override fun toMap(value: Any): Map<String, Any?> =
        encode(value) as? JsonObject
            ?: throw SerializationException("${value.javaClass.name} does not serialize to a JSON object")

    override fun toTree(value: Any?): Any? = decode(encode(value))

    private fun encode(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Char -> JsonPrimitive(value.toString())
        is Boolean -> JsonPrimitive(value)
        is Number -> number(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (key, item) -> key.toString() to encode(item) })
        is Iterable<*> -> JsonArray(value.map(::encode))
        is Array<*> -> JsonArray(value.map(::encode))
        is Prop<*> -> throw SerializationException(
            "Inertia props only work as a direct property of the page props or inside nested maps, " +
                "not inside lists or objects",
        )
        else -> if (value.javaClass.isArray) primitiveArray(value) else encodeObject(value)
    }

    private fun number(value: Number): JsonElement {
        if (value is Double && !value.isFinite() || value is Float && !value.isFinite()) {
            throw SerializationException("JSON cannot represent $value")
        }
        return JsonPrimitive(value)
    }

    private fun primitiveArray(value: Any): JsonElement =
        JsonArray(List(java.lang.reflect.Array.getLength(value)) { encode(java.lang.reflect.Array.get(value, it)) })

    private fun encodeObject(value: Any): JsonElement {
        // A constant with a body has a class of its own
        val type = if (value is Enum<*>) value.declaringJavaClass else value.javaClass
        json.serializersModule.serializerOrNull(type)?.let { return json.encodeToJsonElement(it, value) }
        if (value is Temporal || value is UUID) {
            return JsonPrimitive(value.toString())
        }
        if (type.typeParameters.isNotEmpty()) {
            throw SerializationException(
                "The type arguments of the generic class ${type.name} are unknown at runtime. " +
                    "Pass Json.encodeToJsonElement(value) instead.",
            )
        }
        throw SerializationException("${type.name} is not @Serializable and has no contextual serializer")
    }

    private fun decode(element: JsonElement): Any? = when (element) {
        is JsonNull -> null
        is JsonObject -> element.mapValues { (_, item) -> decode(item) }
        is JsonArray -> element.map(::decode)
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.content == "true" -> true
            element.content == "false" -> false
            else -> element.content.toLongOrNull()
                ?: element.content.toBigIntegerOrNull()
                ?: element.content.toDouble()
        }
    }
}
