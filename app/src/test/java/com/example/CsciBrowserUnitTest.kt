package com.example

import com.example.common.CrashLogManager
import com.example.common.NetscapeBookmarksCodec
import com.example.common.UrlUtils
import com.example.core.adblock.AdBlockEngine
import com.example.core.web.BuiltInTranslationProviders
import com.example.core.web.SpaceFingerprint
import com.example.core.web.TranslationUrls
import com.example.core.web.UserScriptMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsciBrowserUnitTest {

    @Test
    fun urlResolutionAndTrackingStripWork() {
        val search = UrlUtils.resolveInput("kotlin compose", "https://www.bing.com/search?q={searchTerms}")
        assertTrue(search.startsWith("https://www.bing.com/search?q="))

        val domain = UrlUtils.resolveInput("example.com/docs", "https://www.bing.com/search?q={searchTerms}")
        assertEquals("https://example.com/docs", domain)

        val local = UrlUtils.resolveInput("localhost:8080", "https://www.bing.com/search?q={searchTerms}")
        assertEquals("http://localhost:8080", local)

        val cleaned = UrlUtils.stripTrackingParameters("https://example.com/a?id=42&utm_source=x&fbclid=y")
        assertEquals("https://example.com/a?id=42", cleaned)
    }

    @Test
    fun adBlockEngineBlocksAndRespectsExceptions() {
        val rules = AdBlockEngine.compile(
            listOf(
                "! Title: Test",
                "||ads.example.com^",
                "@@||ads.example.com/safe.js^",
                "example.org##.ad-banner"
            )
        )
        assertTrue(rules.shouldBlock("https://ads.example.com/tracker.js", "news.com", emptySet()))
        assertFalse(rules.shouldBlock("https://ads.example.com/safe.js", "news.com", emptySet()))
        assertFalse(rules.shouldBlock("https://ads.example.com/tracker.js", "news.com", setOf("news.com")))
        val cssJs = rules.buildElementHidingScript("sub.example.org", emptySet())
        assertTrue(cssJs != null && cssJs.contains(".ad-banner"))
    }

    @Test
    fun spaceFingerprintAndUserscriptMatcherAreDeterministic() {
        val s1 = SpaceFingerprint.pickSeedExcluding(emptySet())
        val p1 = SpaceFingerprint.profileForSeed(s1)
        val p2 = SpaceFingerprint.profileForSeed(s1)
        assertEquals(p1.id, p2.id)

        val script = SpaceFingerprint.buildFingerprintScript(s1, blockWebRtc = true)
        assertTrue(script.contains("Function.prototype.toString"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertFalse(script.contains("DateTimeFormat"))
        assertFalse(script.contains("getTimezoneOffset"))

        val acceptLang = SpaceFingerprint.acceptLanguageHeader(s1)
        assertTrue(acceptLang.startsWith(p1.language))
        if (p1.languages.size > 1) {
            assertTrue(acceptLang.contains(";q="))
        }

        assertTrue(UserScriptMatcher.matches("https://*.example.com/*", "https://docs.example.com/guide"))
        assertFalse(UserScriptMatcher.matches("https://*.example.com/*", "https://other.org/guide"))
    }

    @Test
    fun adBlockSubdomainFastCacheWorks() {
        val rules = AdBlockEngine.compile(
            listOf(
                "||tracker.example.net^",
                "@@||ok.tracker.example.net^"
            )
        )
        assertTrue(rules.shouldBlock("https://sub.tracker.example.net/pixel.gif", "site.com", emptySet()))
        assertFalse(rules.shouldBlock("https://ok.tracker.example.net/api.js", "site.com", emptySet()))
    }

    @Test
    fun translationAndBookmarkCodecAndCrashRedactionWork() {
        val url = TranslationUrls.buildPageTranslationUrl(BuiltInTranslationProviders.bing, "https://example.com")
        assertTrue(url.contains("translatetheweb.com"))

        val html = "<DT><A HREF=\"https://a.com\">Alpha</A><DT><A HREF=\"https://a.com\">Dup</A>"
        val parsed = NetscapeBookmarksCodec.decode(html, emptySet())
        assertEquals(1, parsed.size)
        assertEquals("Alpha", parsed.first().title)

        val redacted = CrashLogManager.redactSensitiveData("Authorization: Bearer secret_token_123 at https://user:pass@host.com/p?token=abc")
        assertFalse(redacted.contains("secret_token_123"))
        assertFalse(redacted.contains("token=abc"))
        assertFalse(redacted.contains("user:pass"))
    }
}
