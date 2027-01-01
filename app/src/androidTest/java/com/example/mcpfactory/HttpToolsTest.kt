package com.example.mcpfactory

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mcpfactory.tools.HttpTools
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpToolsTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun blocksLoopbackHttpRequestByDefault() {
        val tools = HttpTools(context)
        val args = Json.parseToJsonElement("""{"url":"http://127.0.0.1:8765/health"}""").jsonObject
        val error = runCatching { tools.call("http_request", args) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("private", ignoreCase = true) ||
            error?.message.orEmpty().contains("local", ignoreCase = true))
    }

    @Test
    fun storesAndReadsUserAgent() {
        val tools = HttpTools(context)
        val set = Json.parseToJsonElement("""{"value":"MCP-Test-Agent/1.0"}""").jsonObject
        tools.call("http_set_user_agent", set)
        val result = tools.call("http_get_user_agent", Json.parseToJsonElement("{}").jsonObject)
        assertTrue(result.contains("MCP-Test-Agent/1.0"))
    }

    @Test
    fun acceptsValidProxyConfigurationWithoutConnecting() {
        val tools = HttpTools(context)
        val args = Json.parseToJsonElement("""{"proxy_url":"http://127.0.0.1:8080"}""").jsonObject
        assertTrue(tools.call("http_set_proxy", args).contains("true"))
        tools.call("http_clear_proxy", Json.parseToJsonElement("{}").jsonObject)
    }

    // Live GET/POST and cookie round-trip need internet access and a controlled mock endpoint.
}
