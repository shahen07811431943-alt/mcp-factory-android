package com.example.mcpfactory.runtime

interface ToolRuntime {
    val language: String
    fun run(code: String, argsJson: String): String
    fun test(code: String, testCode: String): Boolean
}
