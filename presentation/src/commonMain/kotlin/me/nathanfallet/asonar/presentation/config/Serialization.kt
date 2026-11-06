package me.nathanfallet.asonar.presentation.config

import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.*
import io.ktor.serialization.kotlinx.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.util.reflect.*
import io.ktor.utils.io.*
import io.ktor.utils.io.charsets.*
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.McpJson

fun Application.configureSerialization() {
    install(ContentNegotiation) {
        register(ContentType.Application.Json, McpAwareJsonConverter())
    }
}

/**
 * The app's usual JSON (`json()`), except for the JSON-RPC messages of the MCP endpoint, which use
 * [McpJson].
 *
 * MCP clients validate every message strictly, and an explicit `null` (`"_meta":null`, `"id":null`…)
 * makes them refuse the `initialize` answer. [McpJson] omits nulls (`explicitNulls = false`); the REST
 * API and the web pages keep their historical output, nulls included, because only values that are
 * [JSONRPCMessage]s (or a batch of them) take the MCP path.
 */
internal class McpAwareJsonConverter(
    private val app: ContentConverter = KotlinxSerializationConverter(DefaultJson),
    private val mcp: ContentConverter = KotlinxSerializationConverter(McpJson),
) : ContentConverter {

    override suspend fun serialize(
        contentType: ContentType,
        charset: Charset,
        typeInfo: TypeInfo,
        value: Any?,
    ): OutgoingContent? = pick(value).serialize(contentType, charset, typeInfo, value)

    override suspend fun deserialize(charset: Charset, typeInfo: TypeInfo, content: ByteReadChannel): Any? =
        app.deserialize(charset, typeInfo, content)

    private fun pick(value: Any?): ContentConverter = when {
        value is JSONRPCMessage -> mcp
        value is List<*> && value.isNotEmpty() && value.all { it is JSONRPCMessage } -> mcp
        else -> app
    }
}
