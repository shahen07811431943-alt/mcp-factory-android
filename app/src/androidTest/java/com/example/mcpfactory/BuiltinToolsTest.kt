package com.example.mcpfactory

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.factory.CreateToolHandler
import com.example.mcpfactory.runtime.PythonRuntime
import com.example.mcpfactory.runtime.JavaScriptRuntime
import com.example.mcpfactory.runtime.ShellRuntime
import com.example.mcpfactory.tools.AndroidTools
import com.example.mcpfactory.tools.BuiltinTools
import com.example.mcpfactory.tools.ToolRegistry
import com.example.mcpfactory.tools.ToolState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BuiltinToolsTest {

    @Test
    fun execCommandPwdReturnsFilesDirSandbox() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val py = PythonRuntime(activity)
                val runtimes = mapOf("python" to py, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())
                val tools = BuiltinTools(activity, registry, runtimes, AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }
                val result = tools.call("exec_command", buildJsonObject { put("command", "pwd") })
                assertEquals(File(activity.filesDir, "sandbox").canonicalPath, result)
                registry.close()
            }
        }
    }

    @Test
    fun runPythonEvaluatesSimpleAddition() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val tools = BuiltinTools(activity, registry, mapOf("python" to PythonRuntime(activity), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }
                assertEquals("2", tools.call("run_python", buildJsonObject {
                    put("code", "print(1 + 1)")
                }).trim())
                registry.close()
            }
        }
    }

    @Test
    fun readFileReturnsPreviouslyWrittenContent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val tools = BuiltinTools(activity, registry, mapOf("python" to PythonRuntime(activity), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }
                val expected = "mcp-read-test"
                tools.call("write_file", buildJsonObject {
                    put("path", "read-test.txt")
                    put("content", expected)
                })
                assertEquals(expected, tools.call("read_file", buildJsonObject {
                    put("path", "read-test.txt")
                }))
                registry.close()
            }
        }
    }

    @Test
    fun writeFilePersistsOnDisk() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val tools = BuiltinTools(activity, registry, mapOf("python" to PythonRuntime(activity), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }
                tools.call("write_file", buildJsonObject {
                    put("path", "write-test.txt")
                    put("content", "persisted")
                })
                assertTrue(File(activity.filesDir, "sandbox/write-test.txt").isFile)
                registry.close()
            }
        }
    }

    @Test
    fun sqlQuerySelectsToolsTableWithoutError() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val tools = BuiltinTools(activity, registry, mapOf("python" to PythonRuntime(activity), "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }
                val result = tools.call("sql_query", buildJsonObject {
                    put("query", "SELECT * FROM tools")
                })
                assertTrue(result.startsWith("["))
                registry.close()
            }
        }
    }

    @Test
    fun createToolCanBecomeActiveAfterApproval() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val py = PythonRuntime(activity)
                val handler = CreateToolHandler(registry, mapOf("python" to py, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())) { _, _ -> true }
                handler.create(buildJsonObject {
                    put("name", "m2_test_tool")
                    put("description", "M2 instrumentation test tool")
                    put("code", """def run(args):
    return 2""")
                    put("test_code", "assert run({}) == 2")
                })
                assertTrue(registry.activeTools().any {
                    it.name == "m2_test_tool" && it.state == ToolState.ACTIVE
                })
                registry.close()
            }
        }
    }
}
