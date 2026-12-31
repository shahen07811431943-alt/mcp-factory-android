package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.runtime.ShellRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShellRuntimeTest {
    @Test
    fun allowsEchoAndLs() {
        val runtime = ShellRuntime()
        assertEquals("hello", runtime.run("echo hello", "{}"))
        assertTrue(runtime.run("ls", "{}").isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShellOperators() {
        ShellRuntime().run("echo safe; uname", "{}")
    }
}
