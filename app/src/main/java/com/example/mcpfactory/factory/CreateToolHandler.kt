package com.example.mcpfactory.factory

import com.example.mcpfactory.runtime.PythonRuntime
import com.example.mcpfactory.tools.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*

class CreateToolHandler(private val registry: ToolRegistry, private val runtime: PythonRuntime) {
    fun create(a: JsonObject): String {
        val n = a["name"]?.jsonPrimitive?.content ?: error("name required")
        require(n.matches(Regex("[a-z][a-z0-9_]{1,63}")) && n != "create_tool")
        val d = a["description"]?.jsonPrimitive?.content ?: error("description required")
        val code = a["test_code"]?.jsonPrimitive?.content ?: error("test_code required")
        val schema = a["inputSchema"]?.toString() ?: """{"type":"object","properties":{}}"""
        registry.audit("create", "name=" + n)
        registry.save(ToolRecord(n, d, schema, code, ToolState.DRAFT))
        registry.audit("test_started", "name=" + n)
        registry.save(ToolRecord(n, d, schema, code, ToolState.TESTING))
        return try {
            runBlocking { withTimeout(30000) { runtime.runAsync(code) } }
            registry.audit("test_passed", "name=" + n)
            registry.save(ToolRecord(n, d, schema, code, ToolState.VERIFIED))
            registry.audit("activate", "name=" + n)
            registry.save(ToolRecord(n, d, schema, code, ToolState.ACTIVE))
            "Tool activated: " + n
        } catch (e: Exception) {
            val m = e.javaClass.simpleName + ": " + (e.message ?: "test failed")
            registry.audit("reject", "name=" + n + " reason=" + m.take(500))
            registry.save(ToolRecord(n, d, schema, code, ToolState.REJECTED, m))
            "Tool rejected: " + m
        }
    }
}
