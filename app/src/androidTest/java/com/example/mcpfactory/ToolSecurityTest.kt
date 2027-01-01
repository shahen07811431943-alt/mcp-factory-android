package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mcpfactory.runtime.PythonRuntime
import com.example.mcpfactory.tools.BuiltinTools
import com.example.mcpfactory.tools.AndroidTools
import com.example.mcpfactory.runtime.JavaScriptRuntime
import com.example.mcpfactory.runtime.ShellRuntime
import com.example.mcpfactory.tools.ToolRecord
import com.example.mcpfactory.tools.ToolRegistry
import com.example.mcpfactory.tools.ToolState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ToolSecurityTest {
    @Test
    fun execCommandRejectsAbsoluteSensitivePathsAndSymlinkEscape() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val registry = ToolRegistry(context)
        val tools = BuiltinTools(context, registry, mapOf("python" to PythonRuntime(context), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(context, registry) { _, _ -> true }) { _, _ -> true }
        for (path in listOf("/etc/passwd", "/proc/self/environ")) {
            var rejected = false
            try {
                tools.call("exec_command", buildJsonObject { put("command", "cat"); put("path", path) })
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue("Must reject " + path, rejected)
        }

        val sandbox = File(context.filesDir, "sandbox").apply { mkdirs() }
        val link = File(sandbox, "outside-link")
        link.delete()
        try {
            java.nio.file.Files.createSymbolicLink(link.toPath(), File("/etc/passwd").toPath())
            var rejected = false
            try {
                tools.call("exec_command", buildJsonObject { put("command", "cat"); put("path", "outside-link") })
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue("Must reject symlink escape", rejected)
        } finally {
            link.delete()
            registry.close()
        }
    }

    @Test
    fun dynamicPythonToolReceivesJsonArguments() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = PythonRuntime(context)
        val result = runtime.runTool(
            "def run(args):\n    return args['a'] + args['b']",
            """{"a":2,"b":3}"""
        )
        assertTrue("Dynamic run(args) must receive decoded JSON arguments", result == "5")
    }

    @Test
    fun sqlQueryReadsActualToolsTableAndRejectsUnicodeSeparators() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val registry = ToolRegistry(context)
        registry.writableDatabase
        registry.save(ToolRecord(
            "sql_smoke_tool",
            "SQL smoke test fixture",
            """{"type":"object","properties":{}}""",
            "def run(args): return 5",
            ToolState.DRAFT
        ))
        val tools = BuiltinTools(context, registry, mapOf("python" to PythonRuntime(context), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(context, registry) { _, _ -> true }) { _, _ -> true }
        val rows = tools.call("sql_query", buildJsonObject { put("query", "SELECT * FROM tools") })
        assertTrue("SELECT must return the inserted tool row", rows.contains("sql_smoke_tool"))

        for (separator in listOf('\u2028', '\u2029')) {
            var rejected = false
            try {
                tools.call("sql_query", buildJsonObject { put("query", "SELECT * FROM tools" + separator) })
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue("Must reject Unicode separator U+" + separator.code.toString(16), rejected)
        }
        registry.close()
    }
}
