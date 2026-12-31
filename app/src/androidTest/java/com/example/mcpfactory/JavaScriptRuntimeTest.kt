package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.runtime.JavaScriptRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JavaScriptRuntimeTest {
    @Test
    fun executesRunFunctionWithJsonArguments() {
        val runtime = JavaScriptRuntime()
        assertEquals(
            "5",
            runtime.run("function run(args) { return args.a + args.b; }", """{"a":2,"b":3}""")
        )
        assertTrue(runtime.test(
            "function run(args) { return args.a + args.b; }",
            "if (run({a: 2, b: 3}) !== 5) throw new Error('bad result');"
        ))
    }
}
