package com.example.mcpfactory.runtime

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PythonRuntime(c: Context) {
    init {
        if (!Python.isStarted()) Python.start(AndroidPlatform(c.applicationContext))
    }

    fun run(code: String): String {
        require(code.length <= 100000) { "Python code is too large" }
        Python.getInstance().getModule("builtins").callAttr("exec", code)
        return "Python code completed"
    }

    /** Executes a dynamic tool in a fresh Python module and passes JSON arguments as a dict. */
    fun runTool(code: String, argumentsJson: String): String {
        require(code.length <= 100000) { "Python code is too large" }
        require(argumentsJson.length <= 100000) { "Tool arguments are too large" }
        val python = Python.getInstance()
        val module = python.getModule("types").callAttr("ModuleType", "mcp_dynamic_tool")
        val globals = module.getAttr("__dict__")
        python.getModule("builtins").callAttr("exec", code, globals)
        val arguments = python.getModule("json").callAttr("loads", argumentsJson)
        val result = module.callAttr("run", arguments)
        return result.toString()
    }

    suspend fun runAsync(code: String): String = withContext(Dispatchers.IO) { run(code) }
}
