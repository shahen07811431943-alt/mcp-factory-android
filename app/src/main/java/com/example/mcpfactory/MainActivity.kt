package com.example.mcpfactory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mcpfactory.mcp.Auth
import com.example.mcpfactory.mcp.McpServer
import com.example.mcpfactory.tools.ToolRecord
import com.example.mcpfactory.tools.ToolRegistry
import com.example.mcpfactory.tools.ToolState
import com.example.mcpfactory.tunnel.CloudflaredTunnel
import com.example.mcpfactory.tunnel.TunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private lateinit var server: McpServer
    private lateinit var auth: Auth
    private lateinit var registry: ToolRegistry
    private val preferences by lazy { getSharedPreferences("mcp_settings", MODE_PRIVATE) }
    private var serverRunning = false
    private lateinit var tunnel: CloudflaredTunnel
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tunnelJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry = ToolRegistry(this)
        auth = Auth(this)
        tunnel = CloudflaredTunnel(this)
        server = McpServer(
            this,
            registry,
            auth,
            ::requestToolApproval,
            hostProvider = { preferences.getString("host", "127.0.0.1") ?: "127.0.0.1" }
        ) { preferences.getInt("port", 8765) }

        setContent {
            MaterialTheme {
                var running by remember { mutableStateOf(serverRunning) }
                var selectedTab by remember { mutableIntStateOf(0) }
                var tools by remember { mutableStateOf(registry.allTools()) }
                var audit by remember { mutableStateOf(registry.recentAudit(100)) }
                var filter by remember { mutableStateOf("ALL") }
                var portText by remember { mutableStateOf(preferences.getInt("port", 8765).toString()) }
                var hostText by remember { mutableStateOf(preferences.getString("host", "127.0.0.1") ?: "127.0.0.1") }
                var token by remember { mutableStateOf(auth.token) }
                var message by remember { mutableStateOf("") }
                var tunnelStatus by remember { mutableStateOf("Idle") }
                var tunnelUrl by remember { mutableStateOf("") }
                var prootEnabled by remember { mutableStateOf(server.isProotEnabled()) }
                var prootInstalled by remember { mutableStateOf(server.isProotInstalled()) }

                fun refreshData() {
                    tools = registry.allTools()
                    audit = registry.recentAudit(100)
                }

                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("MCP Tool Factory", style = MaterialTheme.typography.headlineMedium)
                    Text("Server: ${if (running) "Running" else "Stopped"}")
                    Text("MCP endpoint: $hostText:$portText")
                    Text("Bearer token: $token")
                    Text("Active tools: ${tools.count { it.state == ToolState.ACTIVE }}")
                    if (audit.isNotEmpty()) {
                        Text("Recent activity (last 5):", style = MaterialTheme.typography.titleSmall)
                        audit.take(5).forEach { event ->
                            Text(
                                "${event.event}: ${event.detail.take(90)}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (running) stopMcpServer() else startMcpServer()
                            running = serverRunning
                            message = if (running) "MCP server started" else "MCP server stopped"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (running) "Stop MCP Server" else "Start MCP Server")
                    }
                    Text("Auto-Tunnel: $tunnelStatus")
                    if (tunnelUrl.isNotBlank()) {
                        Text("MCP URL: $tunnelUrl/mcp")
                    }
                    Button(
                        onClick = {
                            try {
                                val port = portText.toIntOrNull()
                                if (port == null || port !in 1024..65535) {
                                    message = "Enter a valid port before starting the tunnel"
                                } else {
                                    preferences.edit().putString("host", "127.0.0.1").putInt("port", port).apply()
                                    hostText = "127.0.0.1"
                                    if (serverRunning) stopMcpServer()
                                    startMcpServer()
                                    running = serverRunning
                                    tunnelJob?.cancel()
                                    tunnelStatus = "Starting"
                                    tunnelUrl = ""
                                    tunnelJob = uiScope.launch {
                                        tunnel.start(port).collect { state ->
                                            when (state) {
                                                TunnelState.Idle -> tunnelStatus = "Idle"
                                                TunnelState.Starting -> tunnelStatus = "Starting"
                                                is TunnelState.Running -> {
                                                    tunnelStatus = "Running"
                                                    tunnelUrl = state.url
                                                }
                                                is TunnelState.Error -> {
                                                    tunnelStatus = "Error: ${state.message}"
                                                    tunnelUrl = ""
                                                }
                                                TunnelState.Stopped -> {
                                                    tunnelStatus = "Stopped"
                                                    tunnelUrl = ""
                                                }
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                tunnelStatus = "Error: ${e.message ?: e.javaClass.simpleName}"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Start MCP Server + Auto-Tunnel") }
                    OutlinedButton(
                        onClick = {
                            tunnel.stop()
                            tunnelJob?.cancel()
                            tunnelJob = null
                            tunnelUrl = ""
                            tunnelStatus = "Stopped"
                            stopMcpServer()
                            running = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Stop Server + Tunnel") }
                    OutlinedButton(
                        enabled = tunnelUrl.isNotBlank(),
                        onClick = {
                            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val value = "MCP URL: $tunnelUrl/mcp\nToken: ${auth.token}"
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MCP connection", value))
                            message = "MCP URL and bearer token copied"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Copy MCP URL + Token") }
                    Text(
                        "Anyone with this URL and bearer token can call the MCP tools exposed by this app. Keep both private.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    TabRow(selectedTabIndex = selectedTab) {
                        listOf("Tools", "Audit log", "Settings").forEachIndexed { index, label ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index; refreshData() },
                                text = { Text(label) }
                            )
                        }
                    }
                    when (selectedTab) {
                        0 -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("ALL", "ACTIVE", "REJECTED", "DISABLED").forEach { state ->
                                    FilterChip(
                                        selected = filter == state,
                                        onClick = { filter = state },
                                        label = { Text(state) }
                                    )
                                }
                            }
                            val visibleTools = tools.filter {
                                filter == "ALL" || it.state.name == filter
                            }
                            if (visibleTools.isEmpty()) {
                                Text("No tools in this filter.")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(visibleTools, key = { it.name }) { tool ->
                                        ToolCard(
                                            tool = tool,
                                            lastUsedAt = audit.firstOrNull {
                                                it.event == "execute" && it.detail.contains("tool=${tool.name}")
                                            }?.createdAt,
                                            onDisable = {
                                                registry.disableTool(tool.name)
                                                refreshData()
                                            },
                                            onDelete = {
                                                registry.deleteTool(tool.name)
                                                refreshData()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        1 -> {
                            if (audit.isEmpty()) {
                                Text("No audit events recorded.")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(audit, key = { it.id }) { event ->
                                        Card(Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(10.dp)) {
                                                Text("#${event.id}  ${event.event}", style = MaterialTheme.typography.titleSmall)
                                                Text(event.detail)
                                                Text(
                                                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.createdAt)),
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            OutlinedTextField(
                                value = hostText,
                                onValueChange = { hostText = it.trim() },
                                label = { Text("Server host (127.0.0.1 or 0.0.0.0)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                if (hostText != "127.0.0.1" && hostText != "0.0.0.0") {
                                    message = "Host must be 127.0.0.1 or 0.0.0.0"
                                } else {
                                    val saveHost = {
                                        preferences.edit().putString("host", hostText).apply()
                                        if (running) { stopMcpServer(); startMcpServer(); running = serverRunning }
                                        message = "Host saved"
                                    }
                                    if (hostText == "0.0.0.0") {
                                        android.app.AlertDialog.Builder(this@MainActivity)
                                            .setTitle("Network exposure warning")
                                            .setMessage("This exposes the server to the network. Ensure you use Tailscale or an encrypted tunnel.")
                                            .setPositiveButton("Continue") { _, _ -> saveHost() }
                                            .setNegativeButton("Cancel", null)
                                            .show()
                                    } else saveHost()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Save host") }
                            OutlinedButton(onClick = {
                                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MCP endpoint", "http://$hostText:$portText/mcp"))
                                message = "MCP address copied"
                            }, modifier = Modifier.fillMaxWidth()) { Text("Copy client address") }
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                                label = { Text("Server port (1024-65535)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val port = portText.toIntOrNull()
                                    if (port == null || port !in 1024..65535) {
                                        message = "Enter a valid port from 1024 to 65535"
                                    } else {
                                        preferences.edit().putInt("port", port).apply()
                                        if (running) {
                                            stopMcpServer()
                                            startMcpServer()
                                            running = serverRunning
                                        }
                                        message = "Port saved"
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save port")
                            }
                            OutlinedButton(
                                onClick = {
                                    token = auth.regenerateToken()
                                    message = "Bearer token regenerated"
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Regenerate Bearer token")
                            }
                            Text("Changing the port restarts the server if it is running.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Enable Alpine PRoot runtime")
                                Switch(
                                    checked = prootEnabled,
                                    onCheckedChange = {
                                        server.setProotEnabled(it)
                                        prootEnabled = it
                                        message = if (it) "Alpine PRoot enabled; first use downloads its runtime" else "Alpine PRoot disabled"
                                    }
                                )
                            }
                            Text("PRoot status: ${if (prootInstalled) "installed" else "not installed"}")
                            OutlinedButton(
                                onClick = { prootInstalled = server.isProotInstalled() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Refresh PRoot status") }
                            Text("PRoot is a userspace environment, not a security sandbox.")
                        }
                    }
                    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.padding(bottom = 2.dp))
                }
            }
        }
    }

    fun startMcpServer() {
        server.start()
        serverRunning = true
    }

    fun stopMcpServer() {
        server.stop()
        serverRunning = false
    }

    fun bearerToken(): String = auth.token

    fun requestToolApproval(name: String, description: String): Boolean {
        if (isFinishing || isDestroyed) return false
        val latch = CountDownLatch(1)
        val approved = AtomicBoolean(false)
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                latch.countDown()
            } else {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Approve tool activation?")
                    .setMessage(
                        "Tool: $name\n\nDescription: $description" +
                            "\n\nCapabilities may include code execution, binary execution, HTTP requests, and Android platform actions. " +
                            "PRoot is not an OS security sandbox; only approve tools you trust."
                    )
                    .setPositiveButton("Approve") { _, _ ->
                        approved.set(true)
                        latch.countDown()
                    }
                    .setNegativeButton("Reject") { _, _ ->
                        approved.set(false)
                        latch.countDown()
                    }
                    .setOnCancelListener {
                        approved.set(false)
                        latch.countDown()
                    }
                    .show()
            }
        }
        return try {
            latch.await(120, TimeUnit.SECONDS) && approved.get()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    override fun onDestroy() {
        if (::tunnel.isInitialized) tunnel.stop()
        tunnelJob?.cancel()
        uiScope.cancel()
        if (::server.isInitialized) server.stop()
        if (::registry.isInitialized) registry.close()
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun ToolCard(
    tool: ToolRecord,
    lastUsedAt: Long?,
    onDisable: () -> Unit,
    onDelete: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(tool.name, style = MaterialTheme.typography.titleMedium)
            Text("State: ${tool.state}")
            Text("Language: ${tool.language}")
            Text("Last used: ${lastUsedAt?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "Not recorded"}")
            Text(tool.description)
            Text("Input schema: ${tool.inputSchema}")
            Text("Code (${tool.language}): ${tool.code}")
            tool.error?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onDisable,
                    enabled = tool.state == ToolState.ACTIVE
                ) {
                    Text("Disable")
                }
                OutlinedButton(onClick = onDelete) {
                    Text("Delete")
                }
            }
        }
    }
}
