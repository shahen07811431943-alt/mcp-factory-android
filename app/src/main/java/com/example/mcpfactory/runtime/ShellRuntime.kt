package com.example.mcpfactory.runtime

import java.util.concurrent.TimeUnit

class ShellRuntime : ToolRuntime {
    override val language: String = "shell"
    private val allowed = setOf("pwd", "ls", "cat", "echo", "uname")

    override fun run(code: String, argsJson: String): String = executeRestricted(code)

    override fun test(code: String, testCode: String): Boolean = try {
        executeRestricted(testCode)
        true
    } catch (_: Exception) {
        false
    }

    private fun executeRestricted(commandLine: String): String {
        require(commandLine.isNotBlank() && commandLine.length <= 4096)
        require(commandLine.none { it in ";|&><`$\n\r" || it == '\\' }) {
            "Shell operators, substitutions and multiline commands are forbidden"
        }
        val tokens = commandLine.trim().split(Regex("\\s+"))
        val command = tokens.first()
        require(command in allowed) { "Shell command is not allowed: $command" }
        require(tokens.none { it.startsWith("/") || it == ".." || it.contains("../") }) {
            "Absolute and parent-traversal paths are forbidden"
        }
        val process = ProcessBuilder(listOf("/system/bin/sh", "-c", commandLine))
            .redirectErrorStream(true)
            .start()
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("Shell command timed out")
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        require(output.length <= 64_000) { "Shell output exceeded limit" }
        check(process.exitValue() == 0) { "Shell command failed: $output" }
        return output.trimEnd()
    }
}
