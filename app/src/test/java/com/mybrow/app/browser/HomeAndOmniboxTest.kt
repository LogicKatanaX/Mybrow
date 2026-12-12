package com.mybrow.app.browser

import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.HOME_SCREEN_URL
import com.mybrow.app.data.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAndOmniboxTest {

    @Test
    fun `defaults to Google search engine and native home screen`() {
        val prefs = BrowserPreferences()
        assertEquals(SearchEngine.GOOGLE, prefs.searchEngine)
        assertTrue(prefs.nativeHomeScreen)
        assertEquals(SearchEngine.GOOGLE, SearchEngine.fromName(null))
        assertEquals(SearchEngine.GOOGLE, SearchEngine.fromName("NON_EXISTENT"))
    }

    @Test
    fun `resolves blank, home url, domains, and search queries accurately`() {
        assertEquals(
            HOME_SCREEN_URL,
            TabManager.resolveAddressOrSearchUrl("   ", SearchEngine.GOOGLE, HOME_SCREEN_URL)
        )
        assertEquals(
            "https://www.google.com",
            TabManager.resolveAddressOrSearchUrl("", SearchEngine.GOOGLE, SearchEngine.GOOGLE.homeUrl)
        )
        assertEquals(
            HOME_SCREEN_URL,
            TabManager.resolveAddressOrSearchUrl(HOME_SCREEN_URL, SearchEngine.GOOGLE, HOME_SCREEN_URL)
        )
        assertEquals(
            "https://wikipedia.org",
            TabManager.resolveAddressOrSearchUrl("wikipedia.org", SearchEngine.GOOGLE, HOME_SCREEN_URL)
        )
        assertEquals(
            "http://localhost:8080",
            TabManager.resolveAddressOrSearchUrl("http://localhost:8080", SearchEngine.GOOGLE, HOME_SCREEN_URL)
        )
        assertEquals(
            "https://www.google.com/search?q=android+browser",
            TabManager.resolveAddressOrSearchUrl("android browser", SearchEngine.GOOGLE, HOME_SCREEN_URL)
        )
        assertEquals(
            "https://duckduckgo.com/?q=privacy",
            TabManager.resolveAddressOrSearchUrl("privacy", SearchEngine.DUCKDUCKGO, HOME_SCREEN_URL)
        )
    }
}
