package com.example.mcpfactory.runtime

import org.mozilla.javascript.Context

class JavaScriptRuntime : ToolRuntime {
    override val language: String = "javascript"

    override fun run(code: String, argsJson: String): String {
        require(code.length <= 100_000 && argsJson.length <= 100_000)
        val cx = Context.enter()
        return try {
            cx.optimizationLevel = -1
            val scope = cx.initStandardObjects()
            cx.evaluateString(scope, code, "tool.js", 1, null)
            val quotedArgs = org.json.JSONObject.quote(argsJson)
            val result = cx.evaluateString(
                scope,
                "JSON.stringify(run(JSON.parse($quotedArgs)))",
                "invoke.js",
                1,
                null
            )
            Context.toString(result)
        } finally {
            Context.exit()
        }
    }

    override fun test(code: String, testCode: String): Boolean = try {
        require(testCode.length <= 100_000)
        val cx = Context.enter()
        try {
            cx.optimizationLevel = -1
            val scope = cx.initStandardObjects()
            cx.evaluateString(scope, code, "tool-test.js", 1, null)
            cx.evaluateString(scope, testCode, "tool-assertions.js", 1, null)
            true
        } finally {
            Context.exit()
        }
    } catch (_: Exception) {
        false
    }
}
