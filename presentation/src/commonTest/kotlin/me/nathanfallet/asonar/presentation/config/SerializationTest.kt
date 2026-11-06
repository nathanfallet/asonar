package me.nathanfallet.asonar.presentation.config

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SerializationTest {

    @Serializable
    private data class Sample(val name: String, val note: String? = null, val kind: String = "default")

    private fun ApplicationTestBuilder.serve() = application {
        configureSerialization()
        routing {
            // The REST way: a DTO with a null and a defaulted field, through the app's ContentNegotiation.
            get("/rest") { call.respond(Sample("a")) }
        }
        mcpStreamableHttp(path = "/mcp") {
            Server(
                Implementation(name = "asonar-test", version = "1"),
                ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null))),
            ).apply {
                addTool(name = "ping", description = "Answers pong", inputSchema = ToolSchema()) {
                    io.modelcontextprotocol.kotlin.sdk.types.CallToolResult(
                        content = listOf(io.modelcontextprotocol.kotlin.sdk.types.TextContent("pong")),
                    )
                }
            }
        }
    }

    private suspend fun ApplicationTestBuilder.rpc(body: String, session: String? = null): HttpResponse =
        client.post("/mcp") {
            // Local, as the SDK's DNS-rebinding protection only lets local hosts through.
            header(HttpHeaders.Host, "127.0.0.1:8080")
            header(HttpHeaders.ContentType, "application/json")
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            header("mcp-protocol-version", "2025-06-18")
            session?.let { header("mcp-session-id", it) }
            setBody(body)
        }

    private fun assertNoNull(element: JsonElement, path: String = "$") {
        when (element) {
            is JsonNull -> throw AssertionError("explicit null at $path — a strict MCP client rejects it")
            is JsonObject -> element.forEach { (key, value) -> assertNoNull(value, "$path.$key") }
            is JsonArray -> element.forEachIndexed { index, value -> assertNoNull(value, "$path[$index]") }
            else -> Unit
        }
    }

    private val initialize =
        """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}"""

    @Test
    fun `the MCP initialize answer carries no explicit null`() = testApplication {
        serve()

        val response = rpc(initialize)

        assertEquals(HttpStatusCode.OK, response.status)
        assertNoNull(Json.parseToJsonElement(response.bodyAsText()))
    }

    @Test
    fun `the MCP tool list carries no explicit null`() = testApplication {
        serve()
        val session = rpc(initialize).headers["mcp-session-id"]

        val response = rpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", session)

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText())
        assertNoNull(body)
        assertTrue("ping" in response.bodyAsText())
    }

    @Test
    fun `an unknown MCP session is a 404 whose error carries no explicit null`() = testApplication {
        serve()

        val response = rpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", "unknown")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertNoNull(Json.parseToJsonElement(response.bodyAsText()))
    }

    @Test
    fun `the REST JSON is untouched, explicit null and defaults included`() = testApplication {
        serve()

        val response = client.get("/rest")

        assertEquals("""{"name":"a","note":null,"kind":"default"}""", response.bodyAsText())
    }
}
