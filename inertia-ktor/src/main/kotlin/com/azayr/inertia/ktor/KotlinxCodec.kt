package com.azayr.inertia.ktor

import com.azayr.inertia.JsonCodec
import com.azayr.inertia.Prop
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.overwriteWith
import kotlinx.serialization.serializerOrNull
import java.time.temporal.Temporal
import java.util.UUID

/**
 * [JsonCodec] for kotlinx.serialization. Maps, collections, arrays and primitives may be nested
 * freely. Other values must be `@Serializable` or have a contextual serializer in [json].
 * `java.time` values and UUIDs without a serializer are written as strings.
 *
 * A class of page props may declare `@Contextual` [Prop] properties.
 */
public class KotlinxCodec(json: Json = Json { encodeDefaults = true }) : JsonCodec {

    private val props = PropSerializer()

    private val json = Json(json) {
        serializersModule = json.serializersModule.overwriteWith(
            SerializersModule { contextual(Prop::class) { props } },
        )
    }

    override fun write(value: Any?): String = json.encodeToString(JsonElement.serializer(), encode(value))

    override fun read(json: String): Any? = decode(this.json.parseToJsonElement(json))

    override fun toMap(value: Any): Map<String, Any?> =
        props.restore {
            encode(value) as? JsonObject
                ?: throw SerializationException("${value.javaClass.name} does not serialize to a JSON object")
        }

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
        is Prop<*> -> throw misplacedProp()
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

/** Carries props through [KotlinxCodec.toMap] untouched, and rejects them anywhere else. */
private class PropSerializer : KSerializer<Prop<*>> {

    /** Marks where a prop was. Random, so that no string of the application can pass for one. */
    private val marker = UUID.randomUUID().toString()
    private val found = ThreadLocal<MutableMap<String, Prop<*>>>()

    override val descriptor = PrimitiveSerialDescriptor("com.azayr.inertia.Prop", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Prop<*>) {
        val props = found.get() ?: throw misplacedProp()
        val key = "$marker:${props.size}"
        props[key] = value
        encoder.encodeString(key)
    }

    override fun deserialize(decoder: Decoder): Prop<*> =
        throw SerializationException("Inertia props cannot be read from JSON")

    /** Puts the props found while encoding an object back in the place of their markers. */
    fun restore(encode: () -> JsonObject): Map<String, Any?> {
        val props = mutableMapOf<String, Prop<*>>()
        found.set(props)
        val encoded = try {
            encode()
        } finally {
            found.remove()
        }
        val result = encoded.mapValues { (_, item) ->
            (item as? JsonPrimitive)?.let { props.remove(it.content) } ?: item
        }
        if (props.isNotEmpty()) {
            throw misplacedProp()
        }
        return result
    }
}

private fun misplacedProp() = SerializationException(
    "Inertia props only work as a direct property of the page props or inside nested maps, " +
        "not inside lists or objects",
)
