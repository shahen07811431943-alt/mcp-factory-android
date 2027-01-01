package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mcpfactory.tools.TermuxBinaryInstaller
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BinaryInstallerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun verifySha256RejectsMismatch() {
        val archive = temporaryFolder.newFile("sample.deb")
        archive.writeText("not a deb archive")
        val installer = TermuxBinaryInstaller()

        assertFalse(
            installer.verifySha256(
                archive,
                "0000000000000000000000000000000000000000000000000000000000000000"
            )
        )
    }
}
