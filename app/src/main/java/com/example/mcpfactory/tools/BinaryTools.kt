package com.example.mcpfactory.tools

import android.content.Context
import android.os.Build
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

data class PackageMetadata(
    val packageName: String,
    val filename: String,
    val sha256: String,
    val depends: List<String>,
    val size: Long
)

interface BinaryInstaller {
    fun fetchPackageMetadata(packageName: String): String
    fun parseMetadata(raw: String): PackageMetadata
    fun downloadDeb(url: String, targetFile: File)
    fun verifySha256(file: File, expectedSha256: String): Boolean
    fun extractDeb(archive: File, destination: File): List<File>
    fun testViaLinker64(executable: File, arguments: List<String>, libraryDirectory: File): String
}

class TermuxBinaryInstaller : BinaryInstaller {
    @Volatile private var cachedIndex: String? = null

    companion object {
        const val METADATA_URL = "https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages"
        private const val MAX_DEB = 50L * 1024L * 1024L
        private const val MAX_EXTRACTED = 150L * 1024L * 1024L
    }

    override fun fetchPackageMetadata(packageName: String): String {
        require(packageName.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}")))
        val index = cachedIndex ?: run {
            val connection = URL(METADATA_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "mcp-factory-android/1.0")
            try {
                check(connection.responseCode == 200) { "Termux metadata HTTP ${connection.responseCode}" }
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    .also { require(it.length <= 40 * 1024 * 1024) { "Metadata index exceeds size limit" } }
                    .also { cachedIndex = it }
            } finally {
                connection.disconnect()
            }
        }
        return index.split(Regex("\\r?\\n\\r?\\n"))
            .firstOrNull { block -> block.lineSequence().any { it.trim() == "Package: $packageName" } }
            ?: error("Package not found: $packageName")
    }

    override fun parseMetadata(raw: String): PackageMetadata {
        val fields = raw.lineSequence().mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }.toMap()
        val name = fields["Package"] ?: error("Metadata missing Package")
        val filename = fields["Filename"] ?: error("Metadata missing Filename")
        require(!filename.startsWith("/") && !filename.split('/').contains("..")) { "Unsafe package filename" }
        val hash = fields["SHA256"] ?: error("Metadata missing SHA256")
        require(hash.matches(Regex("[A-Fa-f0-9]{64}"))) { "Invalid SHA256" }
        val depends = fields["Depends"].orEmpty().split(',')
            .map { it.trim().substringBefore('|').substringBefore(' ').substringBefore('(') }
            .filter { it.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}")) }
        return PackageMetadata(name, filename, hash, depends, fields["Size"]?.toLongOrNull() ?: 0L)
    }

    override fun downloadDeb(url: String, targetFile: File) {
        val parsed = URL(url)
        require(parsed.protocol == "https" && !parsed.host.isNullOrBlank()) { "Binary downloads require an HTTPS host" }
        java.net.InetAddress.getAllByName(parsed.host).forEach { address ->
            require(!(address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress)) {
                "Binary download host resolves to a private or local address"
            }
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        try {
            check(connection.responseCode in 200..299) { "Package download HTTP ${connection.responseCode}" }
            require(connection.contentLengthLong in 1..MAX_DEB) { "Package exceeds 50 MB limit" }
            targetFile.parentFile?.mkdirs()
            connection.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_DEB) { "Package exceeds 50 MB limit" }
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    override fun verifySha256(file: File, expectedSha256: String): Boolean {
        require(expectedSha256.matches(Regex("[A-Fa-f0-9]{64}"))) { "Expected SHA-256 must contain 64 hexadecimal characters" }
        if (!file.isFile) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(actual.toByteArray(), expectedSha256.lowercase().toByteArray())
    }

    override fun extractDeb(archive: File, destination: File): List<File> {
        require(archive.isFile && archive.length() <= MAX_DEB) { "Invalid or oversized deb" }
        val extracted = mutableListOf<File>()
        destination.mkdirs()
        ArArchiveInputStream(archive.inputStream().buffered()).use { ar ->
            var entry = ar.nextArEntry
            while (entry != null) {
                if (entry.name.startsWith("data.tar")) {
                    val payload = File.createTempFile("mcp-data-", ".tar", destination)
                    try {
                        FileOutputStream(payload).use { output ->
                            // ArArchiveInputStream is positioned at this member's data.
                            // copyTo() would also consume every following ar member,
                            // corrupting the data.tar payload. Copy exactly the declared
                            // member length and fail closed on truncated archives.
                            var remaining = entry.length
                            val buffer = ByteArray(16 * 1024)
                            while (remaining > 0L) {
                                val count = ar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                check(count > 0) { "Truncated deb data member: ${entry.name}" }
                                output.write(buffer, 0, count)
                                remaining -= count.toLong()
                            }
                            check(payload.length() == entry.length) {
                                "Deb data member length mismatch: ${entry.name}"
                            }
                        }
                        val source = payload.inputStream().buffered()
                        val tar = when {
                            entry.name.endsWith(".xz") -> TarArchiveInputStream(XZCompressorInputStream(source))
                            entry.name.endsWith(".gz") -> TarArchiveInputStream(GzipCompressorInputStream(source))
                            else -> TarArchiveInputStream(source)
                        }
                        tar.use { input -> extracted += extractTarEntries(input, destination) }
                    } finally {
                        payload.delete()
                    }
                }
                entry = ar.nextArEntry
            }
        }
        return extracted
    }

    fun extractTarGz(archive: File, destination: File): List<File> {
        require(archive.isFile && archive.length() <= MAX_DEB)
        destination.mkdirs()
        return GzipCompressorInputStream(archive.inputStream().buffered()).use { gzip ->
            TarArchiveInputStream(gzip).use { tar -> extractTarEntries(tar, destination) }
        }
    }

    private fun extractTarEntries(tar: TarArchiveInputStream, destination: File): List<File> {
        val extracted = mutableListOf<File>()
        val deferredLinks = mutableListOf<Pair<File, String>>()
        var item = tar.nextTarEntry
        var total = 0L
        while (item != null) {
            val archivePath = item.name.removePrefix("./").removePrefix("/")
            val termuxPrefix = "data/data/com.termux/files/usr/"
            val relative = when {
                archivePath.startsWith(termuxPrefix) -> archivePath.removePrefix(termuxPrefix)
                archivePath.startsWith("usr/") -> archivePath.removePrefix("usr/")
                archivePath.startsWith("bin/") || archivePath.startsWith("lib/") -> archivePath
                else -> ""
            }
            val isBinary = relative.startsWith("bin/") || relative.startsWith("sbin/")
            val isLibrary = relative.startsWith("lib/") && relative.substringAfterLast('/').contains(".so")
            val isProotLoader = relative.startsWith("libexec/proot/")
            if ((isBinary || isLibrary || isProotLoader) &&
                (item.isFile || item.isSymbolicLink || item.isLink)) {
                val output = when {
                    isBinary -> File(File(destination, "bin"), relative.substringAfterLast('/'))
                    isLibrary -> File(File(destination, "lib"), relative.substringAfterLast('/'))
                    else -> File(destination, relative)
                }.canonicalFile
                val allowedRoots = listOf(
                    File(destination, "bin").canonicalFile,
                    File(destination, "lib").canonicalFile,
                    File(destination, "libexec").canonicalFile
                )
                require(allowedRoots.any { output.path.startsWith(it.path + File.separator) }) {
                    "Unsafe archive path"
                }
                output.parentFile?.mkdirs()
                if (item.isFile) {
                    FileOutputStream(output).use { stream ->
                        var remaining = item.size
                        val buffer = ByteArray(16 * 1024)
                        while (remaining > 0) {
                            val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            check(count > 0) { "Truncated archive entry: ${item.name}" }
                            stream.write(buffer, 0, count)
                            remaining -= count
                        }
                    }
                    if (isBinary || isProotLoader) output.setExecutable(true, false)
                    extracted += output
                } else {
                    // Termux shared libraries commonly use SONAME symlinks. Defer
                    // resolving them until regular files from the whole archive exist.
                    deferredLinks += output to item.linkName
                }
            }
            total += item.size
            require(total <= MAX_EXTRACTED) { "Extracted payload exceeds 150 MB" }
            item = tar.nextTarEntry
        }
        for ((output, linkName) in deferredLinks) {
            // Preserve SONAME links instead of copying their targets. A target may
            // be supplied by a dependency package extracted later in the install.
            val rawTarget = linkName.substringAfterLast('/').ifBlank { linkName }
            require(rawTarget.isNotBlank() && rawTarget != "." && rawTarget != ".." &&
                !rawTarget.contains('/') && rawTarget.indexOf(92.toChar()) < 0) {
                "Unsafe package library link: ${output.name} -> $linkName"
            }
            val target = File(output.parentFile, rawTarget)
            output.delete()
            try {
                java.nio.file.Files.createSymbolicLink(output.toPath(), java.nio.file.Paths.get(rawTarget))
            } catch (e: Exception) {
                // Filesystems that reject symlinks can still use a verified target
                // from this package; unresolved links are rejected at final install validation.
                if (target.isFile && target.length() > 0L) target.copyTo(output, overwrite = true)
                else throw IllegalStateException(
                    "Cannot create or resolve package library link: ${output.name} -> $linkName", e
                )
            }
            extracted += output
        }
        extracted.filter { it.name.contains(".so") && !java.nio.file.Files.isSymbolicLink(it.toPath()) }.forEach {
            check(it.isFile && it.length() > 0L) { "Empty shared library extracted: ${it.name}" }
        }
        return extracted
    }

    override fun testViaLinker64(executable: File, arguments: List<String>, libraryDirectory: File): String {
        val binRoot = libraryDirectory.parentFile?.canonicalFile ?: error("Invalid library directory")
        require(executable.isFile && executable.canonicalPath.startsWith(File(binRoot, "bin").canonicalPath + File.separator))
        val outputFile = File.createTempFile("mcp-binary-output-", ".txt", libraryDirectory)
        try {
            val process = ProcessBuilder(listOf("/system/bin/linker64", executable.absolutePath) + arguments)
                .redirectErrorStream(true).redirectOutput(outputFile)
                .apply { environment()["LD_LIBRARY_PATH"] = libraryDirectory.absolutePath }
                .start()
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Binary execution timed out")
            }
            val output = outputFile.readText(Charsets.UTF_8).take(65_536)
            check(process.exitValue() == 0) { "Binary failed: $output" }
            return output
        } finally {
            outputFile.delete()
        }
    }
}

class BinaryTools(
    context: Context,
    private val registry: ToolRegistry,
    private val approval: (String, String) -> Boolean
) {
    private val appContext = context.applicationContext
    private val installer = TermuxBinaryInstaller()
    private val root = File(appContext.filesDir, "termux-tools")
    private val binDir = File(root, "bin")
    private val libDir = File(root, "lib")

    fun installBinary(packageName: String): String {
        require(Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") { "Termux package installer supports arm64-v8a only" }
        require(packageName.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}")))
        check(approval("Install binary: $packageName", "Download and install the Termux package $packageName and its declared dependencies. The package will be executed on this Android device.")) {
            "Installation rejected by user"
        }
        binDir.mkdirs()
        libDir.mkdirs()
        val queue = ArrayDeque<String>()
        val visited = linkedSetOf<String>()
        queue.add(packageName)
        val installed = mutableListOf<String>()
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            require(visited.size <= 64) { "Dependency graph exceeds 64 packages" }
            val metadata = installer.parseMetadata(installer.fetchPackageMetadata(current))
            metadata.depends.forEach { if (!visited.contains(it)) queue.addLast(it) }
            val archive = File(appContext.cacheDir, "$current.deb")
            val url = "https://packages.termux.dev/apt/termux-main/${metadata.filename}"
            try {
                installer.downloadDeb(url, archive)
                check(installer.verifySha256(archive, metadata.sha256)) { "SHA-256 mismatch for package $current" }
                installer.extractDeb(archive, root)
                installed += current
            } finally {
                archive.delete()
            }
        }
        val executable = findExecutable(packageName) ?: error("Package installed, but executable '$packageName' was not found")
        val args = when (packageName) {
            "ffmpeg" -> listOf("-version")
            else -> listOf("--version")
        }
        val version = installer.testViaLinker64(executable, args, libDir)
        val toolName = "binary_$packageName"
        val schema = """{"type":"object","properties":{"arguments":{"type":"array","items":{"type":"string","maxLength":4096},"maxItems":64}}}"""
        registry.save(ToolRecord(
            name = toolName,
            description = "Run the installed $packageName binary with an argument array (no shell).",
            inputSchema = schema,
            code = "",
            state = ToolState.ACTIVE,
            language = "binary",
            executablePath = executable.absolutePath
        ))
        registry.audit("binary_install", "package=$packageName dependencies=${installed.joinToString(",")}")
        return "Installed $packageName; registered $toolName. Version output: ${version.take(512)}"
    }

    fun installFromUrl(url: String, name: String, sha256: String): String {
        require(Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") { "Binary installer supports arm64-v8a only" }
        require(name.matches(Regex("[a-z0-9][a-z0-9_-]{0,63}")))
        require(url.startsWith("https://")) { "Binary URL must use HTTPS" }
        require(sha256.matches(Regex("[A-Fa-f0-9]{64}"))) { "A valid SHA-256 is required" }
        check(approval("Install external binary: $name", "Download and execute a binary from the supplied HTTPS URL after SHA-256 verification.")) {
            "Installation rejected by user"
        }
        binDir.mkdirs()
        libDir.mkdirs()
        val archive = File(appContext.cacheDir, "external-$name.download")
        return try {
            installer.downloadDeb(url, archive)
            check(installer.verifySha256(archive, sha256)) { "SHA-256 mismatch; installation cancelled" }
            val extracted = when {
                url.endsWith(".deb", true) -> installer.extractDeb(archive, root)
                url.endsWith(".tar.gz", true) || url.endsWith(".tgz", true) -> installer.extractTarGz(archive, root)
                else -> {
                    val target = File(binDir, name)
                    archive.copyTo(target, overwrite = true)
                    target.setExecutable(true, false)
                    listOf(target)
                }
            }
            val executable = extracted.firstOrNull { it.parentFile?.canonicalFile == binDir.canonicalFile }
                ?: File(binDir, name).takeIf { it.isFile }
                ?: error("Archive contains no executable under usr/bin or bin")
            val version = installer.testViaLinker64(executable, listOf("--version"), libDir)
            val toolName = "binary_$name"
            registry.save(ToolRecord(
                name = toolName,
                description = "Run the installed $name binary with an argument array (no shell).",
                inputSchema = """{"type":"object","properties":{"arguments":{"type":"array","items":{"type":"string","maxLength":4096},"maxItems":64}}}""",
                code = "", state = ToolState.ACTIVE, language = "binary", executablePath = executable.absolutePath
            ))
            registry.audit("binary_install_url", "name=$name url_host=${URL(url).host}")
            "Installed $name; registered $toolName. Version output: ${version.take(512)}"
        } finally {
            archive.delete()
        }
    }

    fun run(tool: ToolRecord, arguments: JsonObject): String {
        require(tool.language == "binary" && !tool.executablePath.isNullOrBlank())
        val executable = File(tool.executablePath).canonicalFile
        require(executable.path.startsWith(binDir.canonicalPath + File.separator) && executable.isFile) {
            "Registered binary path is invalid"
        }
        val args = arguments["arguments"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
        require(args.size <= 64 && args.all { it.length <= 4096 && !it.contains('\u0000') })
        val output = ByteArrayOutputStream()
        val process = ProcessBuilder(listOf("/system/bin/linker64", executable.absolutePath) + args)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = libDir.absolutePath }
            .start()
        val reader = Thread {
            process.inputStream.use { input ->
                val buffer = ByteArray(4096)
                var remaining = 65_536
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
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(500)
            error("Binary execution timed out")
        }
        reader.join(1000)
        registry.audit("binary_execute", "tool=${tool.name} exit=${process.exitValue()}")
        val text = synchronized(output) { output.toString(Charsets.UTF_8.name()) }
        check(process.exitValue() == 0) { "Binary exited ${process.exitValue()}: $text" }
        return text
    }

    private fun findExecutable(packageName: String): File? {
        val candidates = when (packageName) {
            "imagemagick" -> listOf("magick", "convert")
            else -> listOf(packageName)
        }
        return candidates.map { File(binDir, it) }.firstOrNull { it.isFile }
    }
}
