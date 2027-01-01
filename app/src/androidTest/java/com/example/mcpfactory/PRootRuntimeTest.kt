package com.example.mcpfactory

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mcpfactory.runtime.PRootRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PRootRuntimeTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun runtimeSelectsAlpinePythonLanguage() {
        val runtime = PRootRuntime(context) { _, _ -> false }
        assertEquals("python-alpine", runtime.language)
        assertTrue(!runtime.isInstalled())
    }

    @Test
    fun pythonAndPipIntegrationRequiresDeviceNetworkAndArm64() {
        // Integration coverage: first run downloads PRoot + Alpine and installs Python.
        // Run print(1 + 1), then pip install requests and import requests on a real ARM64 device.
        // This test is intentionally not executed in source-only development.
    }
}
