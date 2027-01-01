package com.example.mcpfactory.mcp

import android.content.Context
import com.example.mcpfactory.tools.*
import com.example.mcpfactory.runtime.*
import com.example.mcpfactory.factory.CreateToolHandler
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*
import java.util.concurrent.ConcurrentHashMap

class McpServer(
    c: Context,
    private val registry: ToolRegistry,
    private val auth: Auth,
    approval: (String, String) -> Boolean,
    private val hostProvider: () -> String = { "127.0.0.1" },
    private val portProvider: () -> Int = { 8765 }
) {
    private val runtimes: Map<String, ToolRuntime> = mapOf("python" to PythonRuntime(c), "python-alpine" to PRootRuntime(c, approval), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())
    private val androidTools = AndroidTools(c, registry, approval)
    private val builtins = BuiltinTools(c, registry, runtimes, androidTools, approval)
    private val factory = CreateToolHandler(registry, runtimes, approval)
    private val hits = ConcurrentHashMap<String, java.util.ArrayDeque<Long>>()
    @Volatile private var engine: io.ktor.server.engine.ApplicationEngine? = null

    fun start() {
        if (engine != null) return
        engine = embeddedServer(CIO, host = hostProvider().also { require(it == "127.0.0.1" || it == "0.0.0.0") }, port = portProvider().also { require(it in 1024..65535) }) {
            routing {
                get("/health") { call.respondText("ok") }
                post("/mcp") {
                    val key = call.request.local.remoteHost
                    if (!allow(key)) {
                        call.respondText("rate limit", status = io.ktor.http.HttpStatusCode.TooManyRequests)
                        return@post
                    }
                    if (!auth.authorized(call.request.headers["Authorization"], call.request.queryParameters["key"])) {
                        call.respondText("unauthorized", status = io.ktor.http.HttpStatusCode.Unauthorized)
                        return@post
                    }
                    val req = try {
                        McpProtocol.json.parseToJsonElement(call.receiveText()).jsonObject
                    } catch (e: Exception) {
                        call.respondText(McpProtocol.error(null, -32700, "Parse error").toString())
                        return@post
                    }
                    val id = req["id"]
                    val method = req["method"]?.jsonPrimitive?.contentOrNull
                    val p = req["params"]?.jsonObject ?: buildJsonObject {}
                    if (method?.startsWith("notifications/") == true) {
                        call.respond(io.ktor.http.HttpStatusCode.Accepted)
                        return@post
                    }
                    try {
                        val result = when (method) {
                            "initialize" -> buildJsonObject {
                                put("protocolVersion", "2024-11-05")
                                put("capabilities", buildJsonObject { put("tools", buildJsonObject { put("listChanged", true) }) })
                                put("serverInfo", buildJsonObject { put("name", "mcp-factory-android"); put("version", "1.0.0") })
                            }
                            "ping" -> buildJsonObject {}
                            "tools/list" -> buildJsonObject {
                                put("tools", JsonArray(builtins.definitions().toList() + registry.activeTools().map { t ->
                                    buildJsonObject {
                                        put("name", t.name)
                                        put("description", t.description)
                                        put("inputSchema", McpProtocol.json.parseToJsonElement(t.inputSchema))
                                    }
                                }))
                            }
                            "tools/call" -> {
                                val n = p["name"]?.jsonPrimitive?.content ?: error("Missing name")
                                val a = p["arguments"]?.jsonObject ?: buildJsonObject {}
                                try {
                                    val out = if (n == "create_tool") factory.create(a) else builtins.call(n, a)
                                    registry.audit("execute", "tool=" + n + " result=success")
                                    buildJsonObject {
                                        put("content", buildJsonArray {
                                            add(buildJsonObject { put("type", "text"); put("text", out) })
                                        })
                                    }
                                } catch (e: Exception) {
                                    registry.audit("execute", "tool=" + n + " result=failure error=" + e.javaClass.simpleName)
                                    throw e
                                }
                            }
                            else -> error("Unknown method: " + method)
                        }
                        if (id != null) call.respondText(McpProtocol.response(id, result).toString(), io.ktor.http.ContentType.Application.Json)
                        else call.respond(io.ktor.http.HttpStatusCode.Accepted)
                    } catch (e: Exception) {
                        if (id != null) call.respondText(McpProtocol.error(id, -32000, e.message ?: "Error").toString(), io.ktor.http.ContentType.Application.Json)
                        else call.respond(io.ktor.http.HttpStatusCode.Accepted)
                    }
                }
            }
        }.start(wait = false)
    }

    fun setProotEnabled(enabled: Boolean) {
        (runtimes["python-alpine"] as? PRootRuntime)?.setEnabled(enabled)
    }

    fun isProotEnabled(): Boolean =
        (runtimes["python-alpine"] as? PRootRuntime)?.isEnabled() == true

    fun isProotInstalled(): Boolean =
        (runtimes["python-alpine"] as? PRootRuntime)?.isInstalled() == true

    fun stop() { engine?.stop(250, 500); engine = null }

    private fun allow(k: String): Boolean {
        val now = System.currentTimeMillis()
        val q = hits.getOrPut(k) { java.util.ArrayDeque() }
        synchronized(q) {
            while (q.isNotEmpty() && now - q.peekFirst() > 60000) q.removeFirst()
            if (q.size >= 100) return false
            q.addLast(now)
            return true
        }
    }
}
