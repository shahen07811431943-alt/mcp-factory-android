package com.example.mcpfactory.tools

import java.io.File
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL

/**
 * Contract for installing verified Android command-line binaries.
 * Installation must only proceed after an explicit user approval gate.
 */
interface BinaryInstaller {
    fun fetchPackageMetadata(packageName: String): String
    fun verifySha256(file: File, expectedSha256: String): Boolean
    fun extractDeb(archive: File, destination: File): List<File>
    fun testViaLinker64(executable: File, arguments: List<String>): String
}

/**
 * Termux package installer skeleton. It does not install or execute packages yet.
 */
class TermuxBinaryInstaller : BinaryInstaller {
    companion object {
        const val METADATA_URL =
            "https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages"
    }

    override fun fetchPackageMetadata(packageName: String): String {
        require(packageName.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}")))
        val connection = URL(METADATA_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "mcp-factory-android/1.0")
        connection.instanceFollowRedirects = false
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Termux metadata HTTP " + connection.responseCode
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            require(text.length <= 32 * 1024 * 1024) { "Metadata exceeds size limit" }
            text.split(Regex("\\r?\\n\\r?\\n")).firstOrNull { block ->
                block.lineSequence().any { it.trim() == "Package: " + packageName }
            } ?: error("Package not found: " + packageName)
        } finally {
            connection.disconnect()
        }
    }

    override fun verifySha256(file: File, expectedSha256: String): Boolean {
        require(expectedSha256.matches(Regex("[A-Fa-f0-9]{64}"))) {
            "Expected SHA-256 must contain exactly 64 hexadecimal characters"
        }
        if (!file.isFile) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(
            actual.lowercase().toByteArray(Charsets.US_ASCII),
            expectedSha256.lowercase().toByteArray(Charsets.US_ASCII)
        )
    }

    override fun extractDeb(archive: File, destination: File): List<File> {
        // TODO: Safely parse ar + tar payloads; reject traversal, links and oversized entries.
        throw NotImplementedError(".deb extraction is not implemented")
    }

    override fun testViaLinker64(executable: File, arguments: List<String>): String {
        // TODO: Resolve dependencies in a private directory and run linker64 with bounded output/time.
        throw NotImplementedError("linker64 binary execution is not implemented")
    }
}
