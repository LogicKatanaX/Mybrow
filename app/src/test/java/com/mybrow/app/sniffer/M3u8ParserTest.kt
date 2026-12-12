package com.mybrow.app.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3u8ParserTest {

    @Test
    fun `parses master playlist and sorts variants highest resolution first`() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",URI="audio/eng.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480,AUDIO="aud"
            480p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,AUDIO="aud"
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            720p/index.m3u8
        """.trimIndent()

        val parsed = M3u8Parser.parse("https://cdn.example.com/video/master.m3u8", master)
        assertTrue(parsed.isMaster)
        assertEquals(3, parsed.variants.size)
        assertEquals("1080p", parsed.variants[0].qualityLabel)
        assertEquals("https://cdn.example.com/video/1080p/index.m3u8", parsed.variants[0].url)
        assertEquals("https://cdn.example.com/video/audio/eng.m3u8", parsed.variants[0].audioUrl)
        assertEquals("720p", parsed.variants[1].qualityLabel)
        assertEquals("480p", parsed.variants[2].qualityLabel)
    }

    @Test
    fun `parses aes128 media playlist segments and sequence numbers`() {
        val media = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:4.0,
            seg10.ts
            #EXTINF:4.5,
            seg11.ts
        """.trimIndent()

        val parsed = M3u8Parser.parse("https://cdn.example.com/video/720p/index.m3u8", media)
        assertFalse(parsed.isMaster)
        assertFalse(parsed.isEncryptedDrm)
        assertEquals(2, parsed.segments.size)
        assertEquals(10L, parsed.segments[0].sequenceNumber)
        assertEquals("https://cdn.example.com/video/720p/seg10.ts", parsed.segments[0].url)
        assertEquals("https://cdn.example.com/video/720p/key.bin", parsed.segments[0].key?.uri)
    }

    @Test
    fun `flags sample-aes as drm protected`() {
        val drmMedia = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://key"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()

        val parsed = M3u8Parser.parse("https://cdn.example.com/drm.m3u8", drmMedia)
        assertTrue(parsed.isEncryptedDrm)
    }
}
