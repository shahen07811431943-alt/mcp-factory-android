package com.example.mcpfactory.factory

import com.example.mcpfactory.runtime.PythonRuntime
import com.example.mcpfactory.tools.ToolRecord
import com.example.mcpfactory.tools.ToolRegistry
import com.example.mcpfactory.tools.ToolState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

class CreateToolHandler(
    private val registry: ToolRegistry,
    private val runtime: PythonRuntime,
    private val approval: (String, String) -> Boolean
) {
    fun create(arguments: JsonObject): String {
        val name = arguments["name"]?.jsonPrimitive?.content ?: error("name required")
        require(name.matches(Regex("[a-z][a-z0-9_]{1,63}")) && name != "create_tool")
        val description = arguments["description"]?.jsonPrimitive?.content ?: error("description required")
        val code = arguments["code"]?.jsonPrimitive?.content ?: error("code required")
        val testCode = arguments["test_code"]?.jsonPrimitive?.content ?: error("test_code required")
        val schema = arguments["inputSchema"]?.toString()
            ?: """{"type":"object","properties":{}}"""

        registry.audit("create", "name=$name")
        if (!approval(name, description)) {
            registry.audit("reject", "name=$name reason=user_denied")
            registry.save(ToolRecord(name, description, schema, code, ToolState.REJECTED, "User denied activation"))
            return "Tool rejected: user denied activation"
        }

        registry.save(ToolRecord(name, description, schema, code, ToolState.DRAFT))
        registry.audit("test_started", "name=$name")
        registry.save(ToolRecord(name, description, schema, code, ToolState.TESTING))
        return try {
            runBlocking { withTimeout(30_000) { runtime.runAsync("$code\n$testCode") } }
            registry.audit("test_passed", "name=$name")
            registry.save(ToolRecord(name, description, schema, code, ToolState.VERIFIED))
            registry.audit("activate", "name=$name approved=true")
            registry.save(ToolRecord(name, description, schema, code, ToolState.ACTIVE))
            "Tool activated: $name"
        } catch (exception: Exception) {
            val errorMessage = exception.javaClass.simpleName + ": " + (exception.message ?: "test failed")
            registry.audit("reject", "name=$name reason=" + errorMessage.take(500))
            registry.save(ToolRecord(name, description, schema, code, ToolState.REJECTED, errorMessage))
            "Tool rejected: $errorMessage"
        }
    }
}
