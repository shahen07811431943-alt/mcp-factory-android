package com.example.mcpfactory.factory
import com.example.mcpfactory.runtime.PythonRuntime
import kotlinx.coroutines.withTimeout
class TestRunner(private val runtime:PythonRuntime){suspend fun test(code:String)=withTimeout(30000){runtime.runAsync(code)}}
