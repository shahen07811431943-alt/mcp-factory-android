package com.example.mcpfactory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mcpfactory.mcp.*
import com.example.mcpfactory.tools.ToolRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private lateinit var server: McpServer
    private lateinit var auth: Auth
    private var serverRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val registry = ToolRegistry(this)
        auth = Auth(this)
        server = McpServer(this, registry, auth, ::requestToolApproval)
        setContent {
            MaterialTheme {
                var running by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("MCP Tool Factory", style = MaterialTheme.typography.headlineMedium)
                    Text("127.0.0.1:8765")
                    Text("Bearer token: " + auth.token)
                    Button(onClick = { if (running) stopMcpServer() else startMcpServer(); running = serverRunning }) {
                        Text(if (running) "Stop server" else "Start server")
                    }
                    Text("Active tools: " + registry.activeTools().size)
                }
            }
        }
    }

    /** Shared entry point for the UI and instrumentation smoke test. */
    fun startMcpServer() { server.start(); serverRunning = true }
    fun stopMcpServer() { server.stop(); serverRunning = false }
    fun bearerToken(): String = auth.token

    /** Blocks the MCP worker while the user reviews the tool's requested execution capability. */
    fun requestToolApproval(name: String, description: String): Boolean {
        if (isFinishing || isDestroyed) return false
        val latch = CountDownLatch(1)
        val approved = AtomicBoolean(false)
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                latch.countDown()
            } else {
                AlertDialog.Builder(this)
                    .setTitle("Approve tool activation?")
                    .setMessage(
                        "Tool: " + name + "\n\nDescription: " + description +
                        "\n\nCapabilities: executes Python code inside this app process. " +
                        "The code may attempt network or file access; this version does not enforce per-tool OS permissions."
                    )
                    .setPositiveButton("Approve") { _, _ -> approved.set(true); latch.countDown() }
                    .setNegativeButton("Reject") { _, _ -> approved.set(false); latch.countDown() }
                    .setOnCancelListener { approved.set(false); latch.countDown() }
                    .show()
            }
        }
        return try { latch.await(120, TimeUnit.SECONDS) && approved.get() } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    override fun onDestroy() {
        if (::server.isInitialized) server.stop()
        super.onDestroy()
    }
}
