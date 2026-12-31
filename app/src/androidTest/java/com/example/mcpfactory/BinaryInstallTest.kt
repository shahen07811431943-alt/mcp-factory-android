package com.example.mcpfactory

import com.example.mcpfactory.tools.TermuxBinaryInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BinaryInstallTest {
    @Test
    fun parsesPackageMetadataAndDependencies() {
        val raw = """
            Package: jq
            Filename: pool/main/j/jq/jq_1.7.1_aarch64.deb
            SHA256: 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
            Size: 12345
            Depends: libonig, libc
        """.trimIndent()
        val parsed = TermuxBinaryInstaller().parseMetadata(raw)
        assertEquals("jq", parsed.packageName)
        assertEquals(listOf("libonig", "libc"), parsed.depends)
        assertEquals(12345L, parsed.size)
    }

    @Test
    fun rejectsUnsafePackageFilename() {
        val raw = """
            Package: bad
            Filename: ../../evil.deb
            SHA256: 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
            Size: 123
        """.trimIndent()
        val error = runCatching { TermuxBinaryInstaller().parseMetadata(raw) }.exceptionOrNull()
        assertTrue(error != null)
    }
}
