package com.example.mcpfactory.tunnel

import android.content.Context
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
            val child = ProcessBuilder(
                binary.absolutePath,
                "tunnel", "--url", "http://127.0.0.1:$localPort", "--no-autoupdate"
            ).redirectErrorStream(true).start()
            process = child
            val reader = child.inputStream.bufferedReader()
            val deadline = System.nanoTime() + 30_000_000_000L
            var publicUrl: String? = null
            while (System.nanoTime() < deadline && child.isAlive && publicUrl == null) {
                if (reader.ready()) {
                    val line = reader.readLine() ?: break
                    publicUrl = extractPublicUrl(line)
                } else {
                    delay(100)
                }
            }
            if (publicUrl == null) {
                stopProcess()
                emit(TunnelState.Error("Cloudflared did not provide a Quick Tunnel URL within 30 seconds"))
                return@flow
            }
            emit(TunnelState.Running(publicUrl))
            while (child.isAlive) {
                if (reader.ready()) {
                    val line = reader.readLine() ?: break
                    val replacement = extractPublicUrl(line)
                    if (replacement != null && replacement != publicUrl) {
                        publicUrl = replacement
                        emit(TunnelState.Running(replacement))
                    }
                } else {
                    delay(250)
                }
            }
            if (process === child) process = null
            emit(TunnelState.Stopped)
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

    private fun ensureBinary(): File {
        val target = File(appContext.filesDir, "cloudflared")
        if (target.isFile && sha256(target) == ARM64_SHA256) {
            target.setExecutable(true, true)
            return target
        }
        target.delete()
        val temp = File(appContext.cacheDir, "cloudflared.download")
        val connection = URL(ARM64_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Cloudflared download HTTP ${connection.responseCode}" }
            check(connection.contentLengthLong in 1..MAX_BINARY_BYTES) { "Unexpected Cloudflared binary size" }
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_BINARY_BYTES) { "Cloudflared binary exceeds size limit" }
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        check(sha256(temp) == ARM64_SHA256) { "Cloudflared SHA-256 verification failed" }
        check(temp.renameTo(target)) { "Unable to install Cloudflared binary" }
        check(target.setExecutable(true, true)) { "Unable to mark Cloudflared executable" }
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
