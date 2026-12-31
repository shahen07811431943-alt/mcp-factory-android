package com.example.mcpfactory.factory

import com.example.mcpfactory.runtime.PythonRunner
import kotlinx.coroutines.withTimeout

class TestRunner(private val runtime: PythonRunner) {
    suspend fun test(code: String) = withTimeout(30_000) { runtime.runAsync(code) }
}
