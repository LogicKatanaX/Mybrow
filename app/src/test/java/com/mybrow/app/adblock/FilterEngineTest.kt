package com.mybrow.app.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterEngineTest {

    @Test
    fun `blocks ad domains and respects exception allowlists`() {
        val engine = FilterEngine().apply {
            loadLines(
                sequenceOf(
                    "||doubleclick.net^",
                    "@@||safe.doubleclick.net^",
                    "||tracker.example.com^\$third-party",
                    "||popads.net^\$popup",
                    "||shrinkme.io^\$popup",
                    "||exosrv.com^",
                    "||magsrv.com^"
                )
            )
        }

        val blocked = engine.evaluateRequest("https://ad.doubleclick.net/banner.js", "news.com")
        assertTrue(blocked is FilterEngine.MatchResult.Block)

        val allowed = engine.evaluateRequest("https://safe.doubleclick.net/ok.js", "news.com")
        assertEquals(FilterEngine.MatchResult.Allow, allowed)

        val thirdPartyBlocked = engine.evaluateRequest("https://tracker.example.com/pixel.js", "other.com")
        assertTrue(thirdPartyBlocked is FilterEngine.MatchResult.Block)

        val firstPartyAllowed = engine.evaluateRequest("https://tracker.example.com/pixel.js", "www.example.com")
        assertEquals(FilterEngine.MatchResult.Allow, firstPartyAllowed)

        val popupBlocked = engine.evaluateRequest(
            requestUrl = "https://popads.net/open",
            pageHost = "stream.io",
            isPopupNavigation = true
        )
        assertTrue(popupBlocked is FilterEngine.MatchResult.Block)

        val redirectorBlocked = engine.evaluateRequest(
            requestUrl = "https://shrinkme.io/xyz",
            pageHost = "stream.io",
            isPopupNavigation = true
        )
        assertTrue(redirectorBlocked is FilterEngine.MatchResult.Block)

        val exoBlocked = engine.evaluateRequest(
            requestUrl = "https://a.exosrv.com/banner.js",
            pageHost = "stream.io",
            resourceType = FilterEngine.ResourceType.SCRIPT
        )
        assertTrue(exoBlocked is FilterEngine.MatchResult.Block)
    }

    @Test
    fun `returns benign surrogate script for anti-adblock probes when enabled`() {
        val engine = FilterEngine().apply {
            loadLines(sequenceOf("||googlesyndication.com^"))
        }

        val surrogateRes = engine.evaluateRequest(
            requestUrl = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            pageHost = "blog.org",
            resourceType = FilterEngine.ResourceType.SCRIPT,
            antiAdblockSurrogatesEnabled = true
        )
        assertTrue(surrogateRes is FilterEngine.MatchResult.Surrogate)

        val hardBlockRes = engine.evaluateRequest(
            requestUrl = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            pageHost = "blog.org",
            resourceType = FilterEngine.ResourceType.SCRIPT,
            antiAdblockSurrogatesEnabled = false
        )
        assertTrue(hardBlockRes is FilterEngine.MatchResult.Block)
    }

    @Test
    fun `cosmetic css filters exclude domain exceptions and bait classes`() {
        val engine = FilterEngine().apply {
            loadLines(
                sequenceOf(
                    "##.ad-banner",
                    "##.adsbox",
                    "example.com##.promo-box",
                    "example.com#@#.ad-banner"
                )
            )
        }

        val css = engine.getCosmeticCssForHost("www.example.com", skipBaitTokens = true)
        assertTrue(css.contains(".promo-box"))
        assertFalse(css.contains(".ad-banner"))
        assertFalse(css.contains(".adsbox"))
    }
}
