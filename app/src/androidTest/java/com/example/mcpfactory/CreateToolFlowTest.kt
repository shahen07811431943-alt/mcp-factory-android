package com.example.mcpfactory

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.factory.CreateToolHandler
import com.example.mcpfactory.runtime.PythonRuntime
import com.example.mcpfactory.runtime.JavaScriptRuntime
import com.example.mcpfactory.runtime.ShellRuntime
import com.example.mcpfactory.tools.BuiltinTools
import com.example.mcpfactory.tools.ToolRegistry
import com.example.mcpfactory.tools.ToolState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreateToolFlowTest {

    @Test
    fun bracketLookupToolIsActivatedAndCallable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val python = PythonRuntime(activity)
                val factory = CreateToolHandler(registry, mapOf("python" to python, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())) { _, _ -> true }
                val builtins = BuiltinTools(activity, registry, mapOf("python" to python, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), com.example.mcpfactory.tools.AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }

                factory.create(buildJsonObject {
                    put("name", "add_numbers")
                    put("description", "Add two numbers")
                    put("code", "def run(args): return args['a'] + args['b']")
                    put("test_code", "assert run({'a': 2, 'b': 3}) == 5")
                })

                assertTrue(registry.activeTools().any {
                    it.name == "add_numbers" && it.state == ToolState.ACTIVE
                })
                assertEquals("5", builtins.call("add_numbers", buildJsonObject {
                    put("a", 2)
                    put("b", 3)
                }))
                registry.close()
            }
        }
    }

    @Test
    fun dictGetToolIsActivatedAndCallable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val python = PythonRuntime(activity)
                val factory = CreateToolHandler(registry, mapOf("python" to python, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())) { _, _ -> true }
                val builtins = BuiltinTools(activity, registry, mapOf("python" to python, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime()), com.example.mcpfactory.tools.AndroidTools(activity, registry) { _, _ -> true }) { _, _ -> true }

                factory.create(buildJsonObject {
                    put("name", "add_numbers_get")
                    put("description", "Add two numbers using dict.get")
                    put("code", "def run(args): return args.get('a') + args.get('b')")
                    put("test_code", "assert run({'a': 2, 'b': 3}) == 5")
                })

                assertTrue(registry.activeTools().any { it.name == "add_numbers_get" })
                assertEquals("5", builtins.call("add_numbers_get", buildJsonObject {
                    put("a", 2)
                    put("b", 3)
                }))
                registry.close()
            }
        }
    }

    @Test
    fun failingTestRejectsToolAndKeepsItOutOfActiveToolsList() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val registry = ToolRegistry(activity)
                val python = PythonRuntime(activity)
                val factory = CreateToolHandler(registry, mapOf("python" to python, "javascript" to JavaScriptRuntime(), "shell" to ShellRuntime())) { _, _ -> true }

                factory.create(buildJsonObject {
                    put("name", "broken_tool")
                    put("description", "Must be rejected")
                    put("code", "def run(args): return 1")
                    put("test_code", "assert run({}) == 2")
                })

                assertFalse(registry.activeTools().any { it.name == "broken_tool" })
                assertEquals(
                    ToolState.REJECTED,
                    registry.findTool("broken_tool")?.state
                )
                registry.close()
            }
        }
    }
}
