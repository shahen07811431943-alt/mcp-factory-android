package com.example.mcpfactory

import com.example.mcpfactory.tunnel.CloudflaredTunnel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TunnelManagerTest {
    @Test
    fun extractsQuickTunnelUrlFromCloudflaredLog() {
        assertEquals(
            "https://sample-name.trycloudflare.com",
            CloudflaredTunnel.extractPublicUrl("INF | Your quick Tunnel has been created! Visit it at https://sample-name.trycloudflare.com")
        )
    }

    @Test
    fun ignoresUnrelatedOrNonQuickTunnelUrls() {
        assertNull(CloudflaredTunnel.extractPublicUrl("https://example.com/path"))
        assertNull(CloudflaredTunnel.extractPublicUrl("no URL yet"))
    }
}
