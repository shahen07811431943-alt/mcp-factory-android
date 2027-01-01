package com.example.mcpfactory

import android.os.Bundle
import android.net.ConnectivityManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.net.HttpURLConnection
import java.net.URL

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
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
                var diagnosticReport by remember { mutableStateOf("") }
                var diagnosticBusy by remember { mutableStateOf(false) }

                fun refreshData() {
                    tools = registry.allTools()
                    audit = registry.recentAudit(100)
                }

                SelectionContainer {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("مصنع أدوات MCP", style = MaterialTheme.typography.headlineMedium)
                    Text("الخادم: ${if (running) "يعمل" else "متوقف"}")
                    Text("عنوان MCP المحلي: $hostText:$portText")
                    Text("رمز المصادقة: مخفي")
                    Text("الأدوات النشطة: ${tools.count { it.state == ToolState.ACTIVE }}")
                    if (audit.isNotEmpty()) {
                        Text("النشاط الأخير (آخر 5):", style = MaterialTheme.typography.titleSmall)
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
                            message = if (running) "تم تشغيل خادم MCP" else "تم إيقاف خادم MCP"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (running) "إيقاف خادم MCP" else "تشغيل خادم MCP")
                    }
                    Text("حالة النفق: " + when { tunnelStatus == "Idle" -> "جاهز"; tunnelStatus == "Starting" -> "جارٍ التشغيل"; tunnelStatus == "Running" -> "متصل"; tunnelStatus == "Stopped" -> "متوقف"; tunnelStatus.startsWith("Error:") -> "خطأ: " + tunnelStatus.removePrefix("Error:"); else -> tunnelStatus })
                    if (tunnelUrl.isNotBlank()) {
                        Text("عنوان MCP للاتصال: $tunnelUrl/mcp?key=${auth.token}")
                    }
                    Button(
                        onClick = {
                            try {
                                val port = portText.toIntOrNull()
                                if (port == null || port !in 1024..65535) {
                                    message = "أدخل منفذاً صالحاً قبل تشغيل النفق"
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
                    ) { Text("تشغيل خادم MCP + Auto-Tunnel") }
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
                    ) { Text("إيقاف الخادم والنفق") }
                    OutlinedButton(
                        enabled = tunnelUrl.isNotBlank(),
                        onClick = {
                            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val value = "$tunnelUrl/mcp?key=${auth.token}"
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MCP connection", value))
                            message = "تم نسخ عنوان MCP ورمز المصادقة"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("نسخ رابط الاتصال إلى Cloud Connect") }
                    Text(
                        "أي شخص يملك هذا العنوان ورمز المصادقة يستطيع استدعاء أدوات MCP في التطبيق. حافظ عليهما سريين.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("التشخيص الشامل", style = MaterialTheme.typography.titleMedium)
                            Text("يجمع حالة التطبيق والخادم والشبكة وDNS وPRoot والنفق وسجل الأخطاء في تقرير واحد. لا يضمّن رمز المصادقة.")
                            Button(
                                enabled = !diagnosticBusy,
                                onClick = {
                                    diagnosticBusy = true
                                    uiScope.launch {
                                        val report = withContext(Dispatchers.IO) {
                                            buildDiagnosticReport(
                                                running = running,
                                                host = hostText,
                                                port = portText,
                                                tunnelStatus = tunnelStatus,
                                                tunnelUrl = tunnelUrl,
                                                prootEnabled = prootEnabled
                                            )
                                        }
                                        diagnosticReport = report
                                        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MCP Factory diagnostic report", report))
                                        diagnosticBusy = false
                                        message = "اكتمل التقرير وتم نسخه. أرسله كاملاً لتحليل المشكلة."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (diagnosticBusy) "جارٍ جمع بيانات التشخيص..." else "إنشاء ونسخ تقرير التشخيص الكامل") }
                            if (diagnosticReport.isNotBlank()) {
                                Text("آخر تقرير — يمكنك تحديد النص ونسخه:", style = MaterialTheme.typography.labelMedium)
                                SelectionContainer {
                                    Text(diagnosticReport, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    TabRow(selectedTabIndex = selectedTab) {
                        listOf("الأدوات", "سجل التدقيق", "الإعدادات").forEachIndexed { index, label ->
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
                                listOf("ALL" to "الكل", "ACTIVE" to "النشطة", "REJECTED" to "المرفوضة", "DISABLED" to "المعطّلة").forEach { (state, label) ->
                                    FilterChip(
                                        selected = filter == state,
                                        onClick = { filter = state },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            val visibleTools = tools.filter {
                                filter == "ALL" || it.state.name == filter
                            }
                            if (visibleTools.isEmpty()) {
                                Text("لا توجد أدوات ضمن هذا التصنيف.")
                            } else {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    visibleTools.forEach { tool ->
                                        ToolCard(
                                            tool = tool,
                                            lastUsedAt = audit.firstOrNull {
                                                it.event == "execute" && it.detail.contains("tool=${tool.name}")
                                            }?.createdAt,
                                            onتعطيل = {
                                                registry.disableTool(tool.name)
                                                refreshData()
                                            },
                                            onحذف = {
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
                                Text("لا توجد أحداث مسجلة.")
                            } else {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    audit.forEach { event ->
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
                                label = { Text("عنوان الخادم (127.0.0.1 أو 0.0.0.0)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                if (hostText != "127.0.0.1" && hostText != "0.0.0.0") {
                                    message = "يجب أن يكون العنوان 127.0.0.1 أو 0.0.0.0"
                                } else {
                                    val saveHost = {
                                        preferences.edit().putString("host", hostText).apply()
                                        if (running) { stopMcpServer(); startMcpServer(); running = serverRunning }
                                        message = "تم حفظ عنوان الخادم"
                                    }
                                    if (hostText == "0.0.0.0") {
                                        android.app.AlertDialog.Builder(this@MainActivity)
                                            .setTitle("تحذير أمني للشبكة")
                                            .setMessage("هذا يتيح الوصول إلى الخادم عبر الشبكة. تأكد من استخدام نفق مشفر.")
                                            .setPositiveButton("متابعة") { _, _ -> saveHost() }
                                            .setNegativeButton("إلغاء", null)
                                            .show()
                                    } else saveHost()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("حفظ عنوان الخادم") }
                            OutlinedButton(onClick = {
                                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MCP endpoint", "http://$hostText:$portText/mcp"))
                                message = "تم نسخ عنوان MCP"
                            }, modifier = Modifier.fillMaxWidth()) { Text("نسخ عنوان العميل") }
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                                label = { Text("منفذ الخادم (1024-65535)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val port = portText.toIntOrNull()
                                    if (port == null || port !in 1024..65535) {
                                        message = "أدخل منفذاً بين 1024 و65535"
                                    } else {
                                        preferences.edit().putInt("port", port).apply()
                                        if (running) {
                                            stopMcpServer()
                                            startMcpServer()
                                            running = serverRunning
                                        }
                                        message = "تم حفظ المنفذ"
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("حفظ المنفذ")
                            }
                            OutlinedButton(
                                onClick = {
                                    token = auth.regenerateToken()
                                    message = "تم تجديد رمز المصادقة"
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("تجديد رمز المصادقة")
                            }
                            Text("تغيير المنفذ يعيد تشغيل الخادم إذا كان يعمل.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("تفعيل بيئة Alpine PRoot")
                                Switch(
                                    checked = prootEnabled,
                                    onCheckedChange = {
                                        server.setProotEnabled(it)
                                        prootEnabled = it
                                        message = if (it) "Alpine PRoot enabled; first use downloads its runtime" else "Alpine PRoot disabled"
                                    }
                                )
                            }
                            Text("حالة PRoot: ${if (prootInstalled) "مثبتة" else "غير مثبتة"}")
                            OutlinedButton(
                                onClick = { prootInstalled = server.isProotInstalled() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("تحديث حالة PRoot") }
                            Text("PRoot بيئة مستخدم وليست عازلاً أمنياً للنظام.")
                        }
                    }
                    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.padding(bottom = 2.dp))
                }
                }
              }
            }
        }
    }

    private fun buildDiagnosticReport(
        running: Boolean,
        host: String,
        port: String,
        tunnelStatus: String,
        tunnelUrl: String,
        prootEnabled: Boolean
    ): String {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US)
            .format(java.util.Date())
        val portNumber = port.toIntOrNull()
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork
        val link = network?.let { connectivity.getLinkProperties(it) }
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        val dns = link?.dnsServers?.mapNotNull { it.hostAddress }?.distinct().orEmpty()
        val transports = buildList {
            if (capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true) add("Wi-Fi")
            if (capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("Mobile")
            if (capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("Ethernet")
            if (capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true) add("VPN")
        }
        val health = if (running && portNumber != null) {
            runCatching {
                val connection = URL("http://127.0.0.1:$portNumber/health").openConnection() as HttpURLConnection
                connection.connectTimeout = 2500
                connection.readTimeout = 2500
                connection.requestMethod = "GET"
                try {
                    val code = connection.responseCode
                    "HTTP $code; body=" + (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText().take(200) }.orEmpty()
                } finally { connection.disconnect() }
            }.getOrElse { "FAILED: ${it.javaClass.simpleName}: ${it.message}" }
        } else "SKIPPED: server is stopped or port is invalid"
        val packageInfo = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        val toolList = runCatching { registry.allTools() }.getOrDefault(emptyList())
        val auditLines = runCatching { registry.recentAudit(60) }.getOrDefault(emptyList())
            .filter { it.event.equals("execute", true) || it.event.contains("error", true) || it.event.contains("fail", true) || it.event.contains("tunnel", true) || it.event.contains("proot", true) }
            .take(30)
            .joinToString("\n") { entry ->
                val detail = entry.detail.replace(Regex("(?i)(key=)[^&\\s]+"), "\\$1[REDACTED]")
                "  #${entry.id} ${entry.event} | ${entry.createdAt} | ${detail.take(500)}"
            }
        val safeTunnel = tunnelUrl.takeIf { it.isNotBlank() }?.let { "$it/mcp (authentication query key intentionally omitted)" } ?: "not available"
        return buildString {
            appendLine("========== MCP FACTORY DIAGNOSTIC REPORT ==========")
            appendLine("Generated: $now")
            appendLine("Report version: 1")
            appendLine()
            appendLine("[DEVICE]")
            appendLine("Manufacturer: ${Build.MANUFACTURER}")
            appendLine("Model: ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("App version: ${packageInfo?.versionName ?: "unknown"} (${packageInfo?.longVersionCode ?: -1})")
            appendLine("Package: $packageName")
            appendLine()
            appendLine("[MCP SERVER]")
            appendLine("UI running state: $running")
            appendLine("Configured bind host: $host")
            appendLine("Configured port: $port")
            appendLine("Local health probe: $health")
            appendLine("Local endpoint: http://127.0.0.1:${portNumber ?: "INVALID"}/mcp")
            appendLine("Authentication: enabled; secret omitted from this report")
            appendLine()
            appendLine("[NETWORK AND DNS]")
            appendLine("Active network: ${network != null}")
            appendLine("Transports: ${transports.joinToString().ifBlank { "unknown" }}")
            appendLine("Internet capability: ${capabilities?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)}")
            appendLine("Validated capability: ${capabilities?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)}")
            appendLine("Link interface: ${link?.interfaceName ?: "unknown"}")
            appendLine("DNS servers: ${dns.joinToString().ifBlank { "none" }}")
            appendLine("Private DNS: ${link?.privateDnsServerName ?: "unknown"}")
            appendLine()
            appendLine("[CLOUDFLARE TUNNEL]")
            appendLine("Tunnel state: $tunnelStatus")
            appendLine("Public MCP URL: $safeTunnel")
            appendLine("Cloudflared binary: packaged ARM64 executable; runtime validation is reflected in tunnel state/logs")
            appendLine()
            appendLine("[PROOT]")
            appendLine("Enabled: $prootEnabled")
            appendLine("Installed check: ${runCatching { server.isProotInstalled() }.getOrElse { "ERROR: ${it.message}" }}")
            appendLine()
            appendLine("[TOOLS]")
            appendLine("Total: ${toolList.size}")
            appendLine("Active: ${toolList.count { it.state == ToolState.ACTIVE }}")
            appendLine("Rejected: ${toolList.count { it.state == ToolState.REJECTED }}")
            appendLine("Disabled: ${toolList.count { it.state == ToolState.DISABLED }}")
            toolList.take(80).forEach { appendLine("  - ${it.name} | ${it.state} | language=${it.language} | error=${it.error ?: "none"}") }
            appendLine()
            appendLine("[RECENT RELEVANT AUDIT EVENTS]")
            appendLine(auditLines.ifBlank { "  No matching events recorded." })
            appendLine()
            appendLine("[DIAGNOSTIC LIMITATIONS]")
            appendLine("- Authentication token and full secret-bearing URL are intentionally excluded.")
            appendLine("- This report tests local /health only; it cannot independently prove that an external MCP client completed initialize/tools/list.")
            appendLine("- The app process cannot inspect remote Cloudflare edge logs.")
            appendLine("========== END REPORT ==========")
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
                    .setTitle("الموافقة على تفعيل الأداة؟")
                    .setMessage(
                        "الأداة: $name\n\nالوصف: $description" +
                            "\n\nقد تشمل الصلاحيات تنفيذ الشيفرات والملفات الثنائية وطلبات HTTP وإجراءات Android. " +
                            "PRoot ليس عازلاً أمنياً على مستوى النظام؛ وافق فقط على الأدوات الموثوقة."
                    )
                    .setPositiveButton("موافقة") { _, _ ->
                        approved.set(true)
                        latch.countDown()
                    }
                    .setNegativeButton("رفض") { _, _ ->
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
    onتعطيل: () -> Unit,
    onحذف: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(tool.name, style = MaterialTheme.typography.titleMedium)
            Text("الحالة: ${tool.state}")
            Text("لغة التنفيذ: ${tool.language}")
            Text("آخر استخدام: ${lastUsedAt?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "غير مسجل"}")
            Text(tool.description)
            Text("مخطط الإدخال: ${tool.inputSchema}")
            Text("الشيفرة (${tool.language}): ${tool.code}")
            tool.error?.let { Text("خطأ: $it", color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onتعطيل,
                    enabled = tool.state == ToolState.ACTIVE
                ) {
                    Text("تعطيل")
                }
                OutlinedButton(onClick = onحذف) {
                    Text("حذف")
                }
            }
        }
    }
}
