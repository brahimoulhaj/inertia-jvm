package com.azayr.inertia.ktor

import com.azayr.inertia.Inertia
import com.azayr.inertia.Prop
import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigInteger
import java.time.LocalDate

class KotlinxCodecTest {

    @Serializable
    data class User(@SerialName("full_name") val name: String, val admin: Boolean = false, val email: String? = null)

    @Serializable
    data class Box<T>(val value: T)

    @Serializable
    data class Page(val title: String, @Contextual val stats: Prop<Int>, @Contextual val more: Prop<Int>? = null)

    @Serializable
    data class Nested(val page: Page)

    class Plain

    enum class Role { ADMIN, USER { override fun toString() = "someone" } }

    private val codec = KotlinxCodec()

    @Test
    fun `writes serializable objects with their defaults and nulls`() {
        assertThat(codec.write(mapOf("user" to User("Ada"), "none" to null)))
            .isEqualTo("""{"user":{"full_name":"Ada","admin":false,"email":null},"none":null}""")
    }

    @Test
    fun `writes nested collections, arrays, enums and dates`() {
        val value = mapOf(
            "list" to listOf(1, 2.5, "x", true), "array" to arrayOf("a"), "ints" to intArrayOf(1, 2),
            "roles" to Role.entries, "day" to LocalDate.of(2026, 1, 2),
        )
        assertThat(codec.write(value)).isEqualTo(
            """{"list":[1,2.5,"x",true],"array":["a"],"ints":[1,2],"roles":["ADMIN","USER"],"day":"2026-01-02"}""",
        )
    }

    @Test
    fun `explains what it cannot write`() {
        assertThatThrownBy { codec.write(mapOf("x" to Plain())) }
            .isInstanceOf(SerializationException::class.java).hasMessageContaining("Plain is not @Serializable")
        assertThatThrownBy { codec.write(Box(1)) }
            .isInstanceOf(SerializationException::class.java).hasMessageContaining("generic class")
        assertThatThrownBy { codec.write(listOf(Inertia.lazy { 1 })) }
            .isInstanceOf(SerializationException::class.java).hasMessageContaining("not inside lists")
        assertThatThrownBy { codec.write(Double.NaN) }.isInstanceOf(SerializationException::class.java)
    }

    @Test
    fun `keeps props that a class declares`() {
        val stats = Inertia.defer { 1 }
        assertThat(codec.toMap(Page("Home", stats)))
            .isEqualTo(mapOf("title" to JsonPrimitive("Home"), "stats" to stats, "more" to JsonNull))
    }

    @Test
    fun `rejects props of nested classes`() {
        val page = Page("Home", Inertia.lazy { 1 })
        assertThatThrownBy { codec.toMap(Nested(page)) }
            .isInstanceOf(SerializationException::class.java).hasMessageContaining("not inside lists or objects")
        assertThatThrownBy { codec.write(page) }
            .isInstanceOf(SerializationException::class.java).hasMessageContaining("not inside lists or objects")
    }

    @Test
    fun `reads JSON into plain values`() {
        assertThat(codec.read("""{"a":[1,2.5,"1",true,null],"b":18446744073709551616}""")).isEqualTo(
            mapOf("a" to listOf(1L, 2.5, "1", true, null), "b" to BigInteger("18446744073709551616")),
        )
    }
}
