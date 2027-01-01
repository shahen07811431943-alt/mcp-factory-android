package com.example.mcpfactory.runtime

import android.content.Context
import android.os.Build
import com.example.mcpfactory.tools.TermuxBinaryInstaller
import kotlinx.serialization.json.JsonObject
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Python runtime inside an Alpine root filesystem using PRoot.
 *
 * PRoot provides a userspace filesystem namespace, NOT a security boundary.
 * It shares the Android app UID, host network, kernel and process capabilities.
 */
class PRootRuntime(
    context: Context,
    private val approval: (String, String) -> Boolean
) : ToolRuntime {
    override val language: String = "python-alpine"
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "alpine-runtime")
    private val rootfs = File(root, "rootfs")
    private val prootHome = File(root, "proot")
    private val prootBin = File(prootHome, "bin/proot")
    private val prootLib = File(prootHome, "lib")
    private val installer = TermuxBinaryInstaller()
    @Volatile private var initialized = false
    @Volatile private var enabled = appContext.getSharedPreferences("mcp_settings", Context.MODE_PRIVATE).getBoolean("proot_enabled", false)
    private val lock = Any()

    fun setEnabled(value: Boolean) {
        enabled = value
        appContext.getSharedPreferences("mcp_settings", Context.MODE_PRIVATE).edit().putBoolean("proot_enabled", value).apply()
    }

    fun isEnabled(): Boolean = enabled

    override fun run(code: String, argsJson: String): String {
        require(code.length <= 100_000 && argsJson.length <= 100_000)
        ensurePython()
        val id = UUID.randomUUID().toString().replace("-", "")
        val toolFile = File(rootfs, "tmp/mcp-$id.py")
        val wrapperFile = File(rootfs, "tmp/mcp-wrapper-$id.py")
        toolFile.parentFile?.mkdirs()
        try {
            toolFile.writeText(code, Charsets.UTF_8)
            wrapperFile.writeText(
                "import json,sys\n" +
                "ns={}\n" +
                "exec(compile(open(sys.argv[1],encoding='utf-8').read(),sys.argv[1],'exec'),ns)\n" +
                "fn=ns.get('run')\n" +
                "if callable(fn):\n" +
                " r=fn(json.loads(sys.argv[2]))\n" +
                " if r is not None: print(r)\n",
                Charsets.UTF_8
            )
            return runInRoot(listOf("/opt/mcp-venv/bin/python", "/tmp/mcp-wrapper-$id.py", "/tmp/mcp-$id.py", argsJson), 30)
        } finally {
            toolFile.delete()
            wrapperFile.delete()
        }
    }

    override fun test(code: String, testCode: String): Boolean = try {
        run(code + "\n" + testCode, "{}")
        true
    } catch (_: Exception) {
        false
    }

    fun pipInstall(packageName: String, version: String = ""): String {
        require(packageName.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) { "Invalid Python package name" }
        require(version.isEmpty() || version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}"))) { "Invalid package version" }
        check(approval("Install Python package: $packageName", "Install the Python package inside the Alpine PRoot environment using pip. The package will execute with this app's Android UID and is not OS-isolated.")) {
            "Python package installation rejected by user"
        }
        ensurePython()
        val spec = if (version.isBlank()) packageName else "$packageName==$version"
        return runInRoot(listOf("/opt/mcp-venv/bin/pip", "install", "--disable-pip-version-check", spec), 300)
    }

    fun isInstalled(): Boolean = rootfs.isDirectory && File(rootfs, "opt/mcp-venv/bin/python").isFile && prootBin.isFile

    /**
     * Starts a Linux ARM64 executable inside the Alpine PRoot filesystem.
     * A real resolv.conf populated from Android LinkProperties avoids Go's
     * Linux resolver falling back to the unavailable [::1]:53 stub on Android.
     */
    fun startExternalProcess(
        hostExecutable: File,
        guestExecutablePath: String,
        arguments: List<String>,
        dnsServers: List<String>
    ): Process {
        require(hostExecutable.isFile) { "External executable is missing" }
        require(guestExecutablePath.startsWith("/usr/local/bin/") && !guestExecutablePath.contains("..")) {
            "Invalid guest executable path"
        }
        require(dnsServers.isNotEmpty()) { "Android did not provide usable DNS servers for PRoot" }
        synchronized(lock) {
            root.mkdirs()
            installProot()
            installAlpineRootfs()

            val validDns = dnsServers.map { it.substringBefore('%') }
                .filter { it.matches(Regex("[0-9a-fA-F:.]+")) }
                .filterNot { it == "127.0.0.1" || it == "::1" }
                .distinct()
            check(validDns.isNotEmpty()) { "No non-loopback Android DNS server is available" }

            val resolver = File(rootfs, "etc/resolv.conf")
            resolver.parentFile?.mkdirs()
            Files.deleteIfExists(resolver.toPath())
            resolver.writeText(validDns.joinToString("\n") { "nameserver $it" } + "\n", Charsets.US_ASCII)

            val guestExecutable = File(rootfs, guestExecutablePath.removePrefix("/"))
            guestExecutable.parentFile?.mkdirs()
            hostExecutable.inputStream().use { input ->
                FileOutputStream(guestExecutable).use { output -> input.copyTo(output) }
            }
            check(guestExecutable.setExecutable(true, false)) { "Unable to prepare executable inside PRoot" }

            val caBundle = File(rootfs, "etc/ssl/certs/ca-certificates.crt")
            if (!caBundle.isFile) {
                runInRoot(listOf("/sbin/apk", "add", "--no-cache", "ca-certificates"), 180)
            }
            check(caBundle.isFile) { "Alpine CA certificates are unavailable" }
        }

        val command = mutableListOf(
            "/system/bin/linker64", prootBin.absolutePath,
            "-r", rootfs.absolutePath, "-0", "-b", "/dev", "-w", "/root",
            guestExecutablePath
        )
        command.addAll(arguments)
        return ProcessBuilder(command)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = prootLib.absolutePath }
            .start()
    }

    private fun ensurePython() {
        check(enabled) { "Alpine PRoot runtime is disabled in Settings" }
        if (initialized && File(rootfs, "opt/mcp-venv/bin/python").isFile) return
        synchronized(lock) {
            if (initialized && File(rootfs, "opt/mcp-venv/bin/python").isFile) return
            require(Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") { "Alpine PRoot currently supports arm64-v8a only" }
            root.mkdirs()
            installProot()
            installAlpineRootfs()
            val apk = runInRoot(listOf("/sbin/apk", "add", "--no-cache", "python3", "py3-pip", "ca-certificates"), 300)
            check(apk.isNotBlank() || File(rootfs, "usr/bin/python3").exists()) { "Alpine Python installation failed" }
            val venv = runInRoot(listOf("/usr/bin/python3", "-m", "venv", "/opt/mcp-venv"), 120)
            check(File(rootfs, "opt/mcp-venv/bin/python").isFile) { "Unable to create Python virtual environment: $venv" }
            initialized = true
        }
    }

    private fun installProot() {
        if (isValidProotInstall()) return
        // A previous interrupted or incomplete install must never be reused.
        prootHome.deleteRecursively()
        prootHome.mkdirs()
        val queue = ArrayDeque<String>()
        val visited = linkedSetOf<String>()
        queue.add("proot")
        while (queue.isNotEmpty()) {
            val packageName = queue.removeFirst()
            if (!visited.add(packageName)) continue
            require(visited.size <= 32) { "PRoot dependency graph too large" }
            val metadata = installer.parseMetadata(installer.fetchPackageMetadata(packageName))
            metadata.depends.forEach { if (!visited.contains(it)) queue.addLast(it) }
            val archive = File(appContext.cacheDir, "proot-$packageName.deb")
            try {
                installer.downloadDeb("https://packages.termux.dev/apt/termux-main/${metadata.filename}", archive)
                check(installer.verifySha256(archive, metadata.sha256)) { "PRoot package SHA-256 mismatch" }
                installer.extractDeb(archive, prootHome)
            } finally {
                archive.delete()
            }
        }
        check(isValidProotInstall()) {
            "Termux PRoot installation is incomplete: executable or shared libraries are missing/empty"
        }
    }

    private fun isValidProotInstall(): Boolean {
        if (!prootBin.isFile || prootBin.length() <= 0L || !prootBin.canRead()) return false
        if (!prootLib.isDirectory) return false
        val libraries = prootLib.walkTopDown()
            .filter { it.name.contains(".so") && (it.isFile || Files.isSymbolicLink(it.toPath())) }
            .toList()
        if (libraries.isEmpty()) return false
        // File.isFile follows valid links; explicitly reject dangling SONAME links
        // so the linker error is reported during installation, not tunnel startup.
        return libraries.all {
            Files.exists(it.toPath()) && it.isFile && it.length() > 0L
        }
    }

    private fun installAlpineRootfs() {
        if (File(rootfs, "etc/alpine-release").isFile) return
        val archive = File(appContext.cacheDir, "alpine-minirootfs.tar.gz")
        val url = ALPINE_URL
        val checksum = downloadText(ALPINE_SHA_URL).trim().substringBefore(' ').lowercase()
        require(checksum.matches(Regex("[a-f0-9]{64}"))) { "Invalid Alpine checksum response" }
        download(url, archive, 20L * 1024L * 1024L)
        check(sha256(archive) == checksum) { "Alpine minirootfs SHA-256 mismatch" }
        val staging = File(root, "rootfs-staging")
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            extractRootfs(archive, staging)
            check(File(staging, "etc/alpine-release").isFile) { "Alpine rootfs is incomplete" }
            rootfs.deleteRecursively()
            check(staging.renameTo(rootfs)) { "Unable to activate Alpine rootfs" }
        } finally {
            archive.delete()
            staging.deleteRecursively()
        }
    }

    private fun extractRootfs(archive: File, destination: File) {
        var total = 0L
        val base = destination.canonicalFile
        GzipCompressorInputStream(archive.inputStream().buffered()).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
                var entry = tar.nextTarEntry
                while (entry != null) {
                    val archiveName = entry.name
                    require(archiveName.isNotBlank() && !archiveName.startsWith("/") && archiveName.indexOf(0.toChar()) < 0) {
                        "Unsafe Alpine archive path: absolute, empty, or invalid entry"
                    }
                    // Tar archives may legitimately encode paths containing harmless
                    // dot segments. Normalize them, then enforce the canonical root
                    // boundary instead of rejecting every occurrence of "..".
                    val normalized = Paths.get(archiveName).normalize()
                    require(normalized.isAbsolute().not() && normalized.nameCount > 0 &&
                        normalized.getName(0).toString().equals("..").not()) {
                        "Unsafe Alpine archive path entry: $archiveName"
                    }
                    val relative = normalized.toString()
                    val output = File(destination, relative).canonicalFile
                    require(output.path == base.path || output.path.startsWith(base.path + File.separator)) {
                        "Alpine archive entry escapes rootfs: $archiveName"
                    }
                    when {
                        entry.isDirectory -> output.mkdirs()
                        entry.isSymbolicLink -> {
                            output.parentFile?.mkdirs()
                            val linkTarget = Paths.get(entry.linkName)
                            val resolvedTarget = if (linkTarget.isAbsolute) {
                                base.toPath().resolve(linkTarget.toString().removePrefix("/"))
                            } else {
                                output.parentFile.toPath().resolve(linkTarget)
                            }.normalize()
                            require(resolvedTarget.startsWith(base.toPath())) { "Alpine symlink escapes rootfs" }
                            runCatching { Files.deleteIfExists(output.toPath()) }
                            val relativeTarget = output.parentFile.toPath().relativize(resolvedTarget)
                            Files.createSymbolicLink(output.toPath(), relativeTarget)
                        }
                        entry.isFile -> {
                            output.parentFile?.mkdirs()
                            FileOutputStream(output).use { stream ->
                                var remaining = entry.size
                                val buffer = ByteArray(16 * 1024)
                                while (remaining > 0) {
                                    val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                    check(count > 0) { "Truncated Alpine archive entry" }
                                    stream.write(buffer, 0, count)
                                    remaining -= count
                                }
                            }
                            if ((entry.mode and 73) != 0) output.setExecutable(true, false)
                        }
                    }
                    total += entry.size
                    require(total <= 250L * 1024L * 1024L) { "Alpine rootfs expands beyond 250 MB" }
                    entry = tar.nextTarEntry
                }
            }
        }
    }

    private fun runInRoot(arguments: List<String>, timeoutSeconds: Long): String {
        check(prootBin.isFile) { "PRoot executable is not installed" }
        val command = mutableListOf(
            "/system/bin/linker64", prootBin.absolutePath,
            "-r", rootfs.absolutePath, "-0", "-b", "/dev", "-w", "/root"
        )
        command.addAll(arguments)
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = prootLib.absolutePath }
            .start()
        val output = ByteArrayOutputStream()
        val reader = Thread {
            process.inputStream.use { input ->
                val buffer = ByteArray(4096)
                var remaining = 131_072
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (remaining > 0) {
                        val kept = minOf(count, remaining)
                        synchronized(output) { output.write(buffer, 0, kept) }
                        remaining -= kept
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(500)
            error("PRoot command timed out after $timeoutSeconds seconds")
        }
        reader.join(1000)
        val text = synchronized(output) { output.toString(Charsets.UTF_8.name()) }
        check(process.exitValue() == 0) { "PRoot command failed (${process.exitValue()}): $text" }
        return text.trimEnd()
    }

    private fun downloadText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        try {
            check(connection.responseCode == 200) { "Checksum HTTP ${connection.responseCode}" }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().take(1024) }
        } finally { connection.disconnect() }
    }

    private fun download(url: String, target: File, maxBytes: Long) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = false
        try {
            check(connection.responseCode == 200) { "Alpine download HTTP ${connection.responseCode}" }
            require(connection.contentLengthLong in 1..maxBytes) { "Alpine rootfs archive size invalid" }
            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "Alpine archive exceeds download limit" }
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally { connection.disconnect() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val ALPINE_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.23/releases/aarch64/alpine-minirootfs-3.23.8-aarch64.tar.gz"
        private const val ALPINE_SHA_URL = ALPINE_URL + ".sha256"
    }
}
