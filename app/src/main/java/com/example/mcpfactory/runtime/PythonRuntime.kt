package com.example.mcpfactory.runtime

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PythonRuntime(context: Context) : PythonRunner, ToolRuntime {
    override val language: String = "python"
    init {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
    }

    override fun run(code: String): String {
        require(code.length <= 100_000) { "Python code is too large" }
        val python = Python.getInstance()
        val quotedCode = python.getModule("json").callAttr("dumps", code).toString()
        val module = python.getModule("types").callAttr("ModuleType", "mcp_builtin_execution")
        val globals = module.get("__dict__") ?: error("Python module globals are unavailable")
        val wrapper = """
            import contextlib
            import io
            _mcp_stdout = io.StringIO()
            with contextlib.redirect_stdout(_mcp_stdout):
                exec($quotedCode, globals())
            _mcp_result = _mcp_stdout.getvalue()
        """.trimIndent()
        python.getModule("builtins").callAttr("exec", wrapper, globals)
        val output = globals.callAttr("get", "_mcp_result").toString()
        return output.trimEnd().ifEmpty { "Python code completed" }
    }

    /** Executes a dynamic tool in a fresh Python module and passes JSON arguments as a dict. */
    override fun runTool(code: String, argumentsJson: String): String {
        require(code.length <= 100_000) { "Python code is too large" }
        require(argumentsJson.length <= 100_000) { "Tool arguments are too large" }
        val python = Python.getInstance()
        val module = python.getModule("types").callAttr("ModuleType", "mcp_dynamic_tool")
        val globals = module.get("__dict__")
        python.getModule("builtins").callAttr("exec", code, globals)
        val arguments = python.getModule("json").callAttr("loads", argumentsJson)
        val result = module.callAttr("run", arguments)
        return result.toString()
    }

    override fun run(code: String, argsJson: String): String = runTool(code, argsJson)

    override fun test(code: String, testCode: String): Boolean = try {
        run("$code\n$testCode")
        true
    } catch (_: Exception) {
        false
    }

    override suspend fun runAsync(code: String): String =
        withContext(Dispatchers.IO) { run(code) }
}
