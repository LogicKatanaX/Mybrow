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

    @Test
    fun `easylist cosmetic and document exceptions do not whitelist network ad domains`() {
        val engine = FilterEngine().apply {
            loadLines(
                sequenceOf(
                    "||doubleclick.net^",
                    "@@||doubleclick.net^\$generichide",
                    "@@||doubleclick.net^\$elemhide",
                    "@@||doubleclick.net^\$document",
                    "||onlypopup.net^",
                    "@@||onlypopup.net^\$popup",
                    "||*ads*.cdn.example^"
                )
            )
        }

        // Network requests to doubleclick.net must STILL be blocked despite $generichide/$elemhide/$document
        val adRes = engine.evaluateRequest(
            requestUrl = "https://ad.doubleclick.net/pixel.js",
            pageHost = "news.com",
            resourceType = FilterEngine.ResourceType.SCRIPT
        )
        assertTrue(adRes is FilterEngine.MatchResult.Block)

        // $popup exception must only allow popups, not network ad subresources
        val subresourceBlocked = engine.evaluateRequest(
            requestUrl = "https://onlypopup.net/ad.js",
            pageHost = "stream.com",
            resourceType = FilterEngine.ResourceType.SCRIPT,
            isPopupNavigation = false
        )
        assertTrue(subresourceBlocked is FilterEngine.MatchResult.Block)

        val popupAllowed = engine.evaluateRequest(
            requestUrl = "https://onlypopup.net/auth",
            pageHost = "stream.com",
            resourceType = FilterEngine.ResourceType.DOCUMENT,
            isPopupNavigation = true
        )
        assertEquals(FilterEngine.MatchResult.Allow, popupAllowed)

        // Wildcard anchored domain rule ||*ads*.cdn.example^ must match
        val wildcardBlocked = engine.evaluateRequest(
            requestUrl = "https://edge-ads-01.cdn.example/banner.js",
            pageHost = "blog.org",
            resourceType = FilterEngine.ResourceType.SCRIPT
        )
        assertTrue(wildcardBlocked is FilterEngine.MatchResult.Block)
    }

    @Test
    fun `redirect blocker stops unsolicited cross-host hijacks while allowing safe links and auth`() {
        val engine = FilterEngine().apply {
            loadLines(sequenceOf("||adsterra.com^", "||popads.net^\$popup"))
        }

        // Unsolicited background JS redirect (no gesture, not 302) to unknown cross-host domain -> blocked
        assertTrue(
            AdBlockManager.evaluateRedirectBlock(
                engine = engine,
                targetUrl = "https://random-offer-hijack.xyz/landing",
                currentHost = "video-site.com",
                hasUserGesture = false,
                isServerRedirect = false
            )
        )

        // Clicked suspicious ad redirect even with gesture -> blocked
        assertTrue(
            AdBlockManager.evaluateRedirectBlock(
                engine = engine,
                targetUrl = "https://trk.monetag.com/click?id=123",
                currentHost = "video-site.com",
                hasUserGesture = true,
                isServerRedirect = false
            )
        )

        // Same-site navigation or user-clicked legitimate cross-site link -> allowed
        assertFalse(
            AdBlockManager.evaluateRedirectBlock(
                engine = engine,
                targetUrl = "https://cdn.video-site.com/watch/123",
                currentHost = "video-site.com",
                hasUserGesture = false,
                isServerRedirect = false
            )
        )
        assertFalse(
            AdBlockManager.evaluateRedirectBlock(
                engine = engine,
                targetUrl = "https://en.wikipedia.org/wiki/Kotlin",
                currentHost = "news-site.com",
                hasUserGesture = true,
                isServerRedirect = false
            )
        )
        assertFalse(
            AdBlockManager.evaluateRedirectBlock(
                engine = engine,
                targetUrl = "https://accounts.google.com/o/oauth2/v2/auth",
                currentHost = "app-site.com",
                hasUserGesture = false,
                isServerRedirect = false
            )
        )
    }
}
