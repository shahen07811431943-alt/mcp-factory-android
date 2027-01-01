package com.example.mcpfactory.runtime

/**
 * Common execution contract for in-process and future OS-isolated Python runners.
 */
interface PythonRunner {
    fun run(code: String): String
    fun runTool(code: String, argumentsJson: String): String
    suspend fun runAsync(code: String): String
}

/**
 * NOT A SECURITY SANDBOX YET.
 *
 * TODO: package a compatible Android aarch64/x86_64 Python runtime and its shared
 * libraries, establish a private IPC protocol, and apply OS-enforced resource limits.
 * Android's linker64 alone cannot execute Python without a compatible libpython and
 * its dependent libraries.
 */
class SandboxedPythonRuntime(
    private val processBuilderFactory: (List<String>) -> ProcessBuilder = { command ->
        ProcessBuilder(command)
    }
) : PythonRunner {

    private fun prepareProcess(code: String): ProcessBuilder {
        require(code.length <= 100_000) { "Python code is too large" }
        // TODO: Resolve a verified private runtime path and pass code over bounded IPC.
        val command = listOf(
            "/system/bin/linker64",
            "--library-path", "TODO_RUNTIME_LIBRARY_PATH",
            "TODO_PYTHON_LAUNCHER",
            "-c", code
        )
        return processBuilderFactory(command)
    }

    override fun run(code: String): String {
        prepareProcess(code)
        throw NotImplementedError("needs linker64 + libpython3.12.so")
    }

    override fun runTool(code: String, argumentsJson: String): String {
        require(argumentsJson.length <= 100_000) { "Tool arguments are too large" }
        prepareProcess(code)
        // TODO: Send arguments as JSON over IPC and collect a bounded structured result.
        throw NotImplementedError("needs linker64 + libpython3.12.so")
    }

    override suspend fun runAsync(code: String): String = run(code)
}
