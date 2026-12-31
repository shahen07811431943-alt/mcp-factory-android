package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.runtime.SandboxedPythonRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SandboxedPythonRuntimeTest {

    @Test
    fun runPreparesLinker64ProcessBuilderBeforeReportingMissingRuntime() {
        var capturedCommand: List<String>? = null
        val runtime = SandboxedPythonRuntime { command ->
            capturedCommand = command
            ProcessBuilder(command)
        }

        try {
            runtime.run("print(1 + 1)")
            throw AssertionError("Expected incomplete runtime to fail explicitly")
        } catch (expected: NotImplementedError) {
            assertEquals("needs linker64 + libpython3.12.so", expected.message)
        }

        assertTrue(capturedCommand != null)
        assertEquals("/system/bin/linker64", capturedCommand?.first())
    }
}
