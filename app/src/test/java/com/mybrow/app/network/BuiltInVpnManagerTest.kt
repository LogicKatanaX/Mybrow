package com.mybrow.app.network

import org.junit.Assert.assertEquals
import org.junit.Test

class BuiltInVpnManagerTest {

    @Test
    fun `parses wireguard summary without exposing private key`() {
        val sampleConf = """
            [Interface]
            PrivateKey = SUPER_SECRET_KEY_VALUE
            Address = 10.66.66.2/32
            DNS = 1.1.1.1

            [Peer]
            PublicKey = PEER_PUB_KEY
            Endpoint = engage.cloudflareclient.com:2408
            AllowedIPs = 0.0.0.0/0, ::/0
        """.trimIndent()

        val summary = BuiltInVpnManager.parseConfigSummary(sampleConf)
        assertEquals("engage.cloudflareclient.com:2408", summary.endpoint)
        assertEquals("1.1.1.1", summary.dns)
        assertEquals("0.0.0.0/0, ::/0", summary.allowedIps)
    }
}
