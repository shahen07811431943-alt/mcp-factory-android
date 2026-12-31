package com.example.mcpfactory.tunnel

import android.content.Context
import android.net.ConnectivityManager
import com.example.mcpfactory.runtime.PRootRuntime
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface TunnelState {
    data object Idle : TunnelState
    data object Starting : TunnelState
    data class Running(val url: String) : TunnelState
    data class Error(val message: String) : TunnelState
    data object Stopped : TunnelState
}

/**
 * Runs Cloudflare Quick Tunnel against the loopback-only MCP endpoint.
 * The executable is downloaded from a pinned official release and SHA-256 verified.
 */
class CloudflaredTunnel(context: Context) {
    private val appContext = context.applicationContext
    private val prootRuntime = PRootRuntime(appContext) { _, _ -> true }
    @Volatile private var process: Process? = null

    fun start(localPort: Int): Flow<TunnelState> = flow {
        emit(TunnelState.Starting)
        try {
            require(localPort in 1024..65535) { "Invalid local port" }
            require(Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") {
                "Auto-Tunnel currently supports arm64-v8a only"
            }
            val binary = ensureBinary()
            stopProcess()
            val child = prootRuntime.startExternalProcess(
                hostExecutable = binary,
                guestExecutablePath = "/usr/local/bin/cloudflared",
                arguments = listOf(
                    "tunnel", "--protocol", "http2", "--edge-ip-version", "4",
                    "--url", "http://127.0.0.1:$localPort", "--no-autoupdate", "--loglevel", "info"
                ),
                dnsServers = getAndroidDnsServers()
            )
            process = child

            // Drain stdout continuously to avoid blocking cloudflared while it connects.
            val output = java.util.concurrent.LinkedBlockingQueue<String>()
            Thread({
                runCatching {
                    child.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line -> output.offer(line) }
                    }
                }
            }, "cloudflared-output").apply { isDaemon = true; start() }

            val recentLogs = ArrayDeque<String>()
            val deadline = System.nanoTime() + 90_000_000_000L
            var publicUrl: String? = null
            while (System.nanoTime() < deadline && child.isAlive && publicUrl == null) {
                val line = output.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (line != null) {
                    if (recentLogs.size >= 12) recentLogs.removeFirst()
                    recentLogs.addLast(line.take(240))
                    publicUrl = extractPublicUrl(line)
                }
            }
            if (publicUrl == null) {
                val exit = if (child.isAlive) "still running" else "exit code ${runCatching { child.exitValue() }.getOrDefault(-1)}"
                val details = recentLogs.joinToString(" | ").ifBlank { "No output received from cloudflared" }
                stopProcess()
                emit(TunnelState.Error("Quick Tunnel URL not received after 90 seconds ($exit). Logs: $details"))
                return@flow
            }
            emit(TunnelState.Running(publicUrl))
            while (child.isAlive) {
                val line = output.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                if (recentLogs.size >= 12) recentLogs.removeFirst()
                recentLogs.addLast(line.take(240))
                val replacement = extractPublicUrl(line)
                if (replacement != null && replacement != publicUrl) {
                    publicUrl = replacement
                    emit(TunnelState.Running(replacement))
                }
            }
            if (process === child) process = null
            emit(TunnelState.Error("Cloudflared stopped unexpectedly. Logs: " + recentLogs.joinToString(" | ")))
        } catch (e: Exception) {
            stopProcess()
            emit(TunnelState.Error("${e.javaClass.simpleName}: ${e.message ?: "Tunnel startup failed"}"))
        }
    }.flowOn(Dispatchers.IO)

    fun stop() = stopProcess()

    @Synchronized
    private fun stopProcess() {
        val active = process
        process = null
        if (active != null) {
            runCatching { active.destroy() }
            if (runCatching { active.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false).not()) {
                runCatching { active.destroyForcibly() }
            }
            runCatching { active.inputStream.close() }
        }
    }

    private fun getAndroidDnsServers(): List<String> {
        val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork
            ?: error("Android has no active network. Connect to Wi-Fi or mobile data and retry.")
        val properties = connectivity.getLinkProperties(network)
            ?: error("Android could not provide network DNS settings.")
        val servers = properties.dnsServers.mapNotNull { it.hostAddress }
            .map { it.substringBefore('%') }
            .filterNot { it == "127.0.0.1" || it == "::1" }
            .distinct()
        check(servers.isNotEmpty()) {
            "Android returned no usable DNS server. Check the network or Private DNS settings."
        }
        return servers
    }
    private fun ensureBinary(): File {
        // Use PackageManager-extracted nativeLibraryDir: filesDir may be mounted noexec.
        val target = File(appContext.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        check(target.isFile) { "Cloudflared Android executable is missing from the APK. Reinstall the latest build." }
        check(sha256(target) == ARM64_SHA256) { "Packaged Cloudflared SHA-256 verification failed" }
        check(target.canExecute()) { "Android did not mark the packaged Cloudflared executable as executable" }
        return target
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_BINARY_BYTES = 50L * 1024L * 1024L
        private const val ARM64_URL =
            "https://github.com/cloudflare/cloudflared/releases/download/2026.12.1/cloudflared-linux-arm64"
        private const val ARM64_SHA256 =
            "b577984c074b37547753266775915340caf31b43893d26f62093bec172b89ae9"
        private val QUICK_TUNNEL_REGEX =
            Regex("https://[a-z0-9-]+\\.trycloudflare\\.com", RegexOption.IGNORE_CASE)

        internal fun extractPublicUrl(line: String): String? =
            QUICK_TUNNEL_REGEX.find(line)?.value
    }
}
