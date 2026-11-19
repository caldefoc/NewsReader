package com.newsreader.service

import com.newsreader.service.reader.HtmlSanitizer
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class HtmlSanitizerTest {
    private val base = "https://example.org/news/story"
    private fun clean(html: String, link: String? = base) = Jsoup.parseBodyFragment(HtmlSanitizer.sanitize(html, link))

    @Test fun keepsStructureAndOnlyNecessaryAttributes() {
        val doc = clean("""<h2 id="part">Title</h2><p>Hello <strong>bold</strong> <em>italic</em><br></p><blockquote>Quote</blockquote><pre><code>x &lt; y</code></pre><ul><li>One</li></ul><ol start="2"><li>Two</li></ol><table><thead><tr><th colspan="2">Head</th></tr></thead><tbody><tr><td>Cell</td></tr></tbody></table><img src="../pic.png" alt="Picture" title="Caption"><a href="#part">Jump</a>""")
        assertEquals(8, doc.select("h2, strong, em, blockquote, pre, ul, ol, table").size)
        assertEquals("https://example.org/pic.png", doc.selectFirst("img")!!.attr("src"))
        assertEquals("Picture", doc.selectFirst("img")!!.attr("alt"))
        assertEquals("$base#part", doc.selectFirst("a")!!.attr("href"))
        assertEquals("part", doc.selectFirst("h2")!!.id())
        assertEquals("2", doc.selectFirst("th")!!.attr("colspan"))
        assertTrue(doc.text().contains("x < y"))
    }

    @Test fun dropsDangerousSubtreesAndAttributes() {
        val doc = clean("""<script>BAD_SCRIPT</script><style>BAD_STYLE</style><form>BAD_FORM<input value="secret"><button>BAD_BUTTON</button></form><iframe>BAD_FRAME</iframe><object>BAD_OBJECT</object><embed src="https://evil.invalid"><svg><text>BAD_SVG</text></svg><math><mi>BAD_MATH</mi></math><base href="https://evil.invalid/"><meta http-equiv="refresh" content="0;url=https://evil.invalid"><link href="https://evil.invalid"><p onclick="bad()" style="color:red">Good</p><a href="/ok" ping="https://evil.invalid" target="_blank">Link</a><img src="/ok.png" srcset="https://evil.invalid 2x" onerror="bad()">""")
        assertFalse(doc.html().contains("BAD_"))
        assertTrue(doc.select("script,style,form,input,button,iframe,object,embed,svg,math,base,meta,link").isEmpty())
        assertTrue(doc.select("[onclick],[style],[ping],[target],[srcset],[onerror]").isEmpty())
        assertEquals("https://example.org/ok", doc.selectFirst("a")!!.attr("href"))
    }

    @Test fun decodedObfuscationAndProhibitedReferencesAreRemoved() {
        val urls = listOf("javascript:alert(1)", "jav&#x61;script:alert(1)", "java&#10;script:alert(1)",
            "data:text/html,bad", "file:///secret", "content://provider/secret", "intent://x", "blob:https://example.org/x",
            "https://user:pass@example.org/x", "//user@example.org/x", "https://example.org\\@evil.invalid/x",
            "https:/evil.invalid", "https:evil.invalid", "https:///evil.invalid", "https://:443/x", "https://example.org:bad/x",
            "https://example.org:99999/x", "https://example.org/%0aX", "https://example.org/%5cX", "https://example.org/%250aX",
            "https://example.org&#9;/x", "http ://evil.invalid", "1http://evil.invalid", "%6aavascript:alert(1)")
        urls.forEach { url ->
            val doc = clean("<a href=\"$url\">link</a><img src=\"$url\">")
            assertFalse(url, doc.selectFirst("a")!!.hasAttr("href"))
            assertFalse(url, doc.selectFirst("img")!!.hasAttr("src"))
        }
    }

    @Test fun relativeAndAbsoluteReferencesUseOriginalBaseNotHtmlBase() {
        val doc = clean("""<base href="https://evil.invalid/"><a href="?a=1&amp;b=2#frag">query</a><img src="//cdn.example.org/a.png"><a href="HTTP://other.example.org/a#b">absolute</a>""")
        assertEquals("https://example.org/news/story?a=1&b=2#frag", doc.select("a")[0].attr("href"))
        assertEquals("https://cdn.example.org/a.png", doc.selectFirst("img")!!.attr("src"))
        assertEquals("http://other.example.org/a#b", doc.select("a")[1].attr("href"))
    }

    @Test fun unsafeOrMissingBaseCannotResolveRelativeReferences() {
        listOf(null, "", "file:///tmp/page", "javascript:bad", "https://user:pass@example.org/", "https:/example.org").forEach { base ->
            assertNull(HtmlSanitizer.validatedArticleUrl(base))
            val doc = clean("""<a href="/relative">relative</a><a href="#part">fragment</a><img src="https://safe.example.org/a.png">""", base)
            assertTrue(doc.select("a[href]").isEmpty())
            assertEquals("https://safe.example.org/a.png", doc.selectFirst("img")!!.attr("src"))
        }
    }

    @Test fun emptyInputIsEmptyAndOversizedInputIsVisibleNotTruncated() {
        assertEquals("", HtmlSanitizer.sanitize("", base))
        val result = HtmlSanitizer.sanitize("X".repeat(5 * 1024 * 1024 + 1), base)
        assertTrue(result.contains("too large", ignoreCase = true))
        assertFalse(result.contains("XXXXX"))
        assertEquals("ok", clean("ok").text())
    }

    @Test fun aggregateReferenceExpansionReturnsVisibleFallbackWithoutHugeFixture() {
        val longBase = "https://example.org/" + "x".repeat(60 * 1024) + "/story"
        assertEquals(longBase, HtmlSanitizer.validatedArticleUrl(longBase))
        val fallback = HtmlSanitizer.sanitize("x".repeat(5 * 1024 * 1024 + 1), base)
        // At most ~6 MiB even before the fix, not the multi-GiB hostile case.
        for (element in listOf("<img src='p'>", "<a href='p'>link</a>", "<a href='#part'>jump</a>")) {
            val source = element.repeat(100)
            assertTrue(source.length < 4096)
            val result = HtmlSanitizer.sanitize(source, longBase)
            assertTrue("Aggregate expansion for $element must return the fallback", result == fallback)
        }
        val ordinary = clean("<img src='p'><a href='#part'>jump</a>", longBase)
        assertEquals(longBase.substringBeforeLast('/') + "/p", ordinary.selectFirst("img")!!.attr("src"))
        assertEquals("$longBase#part", ordinary.selectFirst("a")!!.attr("href"))
    }

    @Test fun expansionBudgetIncludesOriginalInputNotOnlyRewrittenAttributes() {
        val longBase = "https://example.org/" + "x".repeat(60 * 1024) + "/story"
        val source = "x".repeat(5 * 1024 * 1024 - 1024) + "<img src='p'>"
        assertTrue(source.length < 5 * 1024 * 1024)
        val result = HtmlSanitizer.sanitize(source, longBase)
        assertTrue(result.contains("too large"))
        assertTrue(result.length < 100)
    }

    @Test fun legacyBaseAndReferencesHaveReaderOnlyLengthBoundary() {
        val oversized = "https://example.org/" + "x".repeat(64 * 1024)
        assertNull(HtmlSanitizer.validatedArticleUrl(oversized))
        assertTrue(clean("<img src='p'><a href='#part'>jump</a>", oversized).select("[src],[href]").isEmpty())
        val doc = clean("<img src='$oversized'><a href='${"x".repeat(64 * 1024 + 1)}'>link</a>")
        assertTrue(doc.select("[src],[href]").isEmpty())
    }

    @Test fun rejectsMalformedNetworkAuthoritiesBeforeResolving() {
        for (reference in listOf("///evil.invalid/x", "////evil.invalid/x", "//:443/x", "//example.org:/x")) {
            val doc = clean("<a href=\"$reference\">link</a><img src=\"$reference\">")
            assertTrue(reference, doc.select("a[href], img[src]").isEmpty())
        }
    }

    @Test fun preservesUtf8PathsEncodedSpacesAndLiteralPercentWithoutTreatingBytesAsControls() {
        val url = "https://example.org/%E2%82%AC/%D0%90/a%20b?discount=10%25#part"
        assertEquals(url, HtmlSanitizer.validatedArticleUrl(url))
        assertEquals(url, clean("<a href=\"$url\">unicode</a>").selectFirst("a")!!.attr("href"))
        assertNull(HtmlSanitizer.validatedArticleUrl("https://example.org/%C2%80"))
    }

    @Test fun deeplyNestedPercentEscapesFailClosedWithBoundedValidationWork() {
        val url = "https://example.org/%" + "25".repeat(32) + "41"
        assertNull(HtmlSanitizer.validatedArticleUrl(url))
        assertTrue(clean("<a href=\"$url\">link</a>").select("a[href]").isEmpty())
    }

    @Test fun articlePolicyAcceptsHttpAndFragmentsButNeverCredentials() {
        assertEquals("http://example.org/a#b", HtmlSanitizer.validatedArticleUrl("HTTP://example.org/a#b"))
        assertEquals("https://[::1]:8443/a", HtmlSanitizer.validatedArticleUrl("https://[::1]:8443/a"))
        assertNull(HtmlSanitizer.validatedArticleUrl("https://name:password@example.org/a"))
        assertNull(HtmlSanitizer.validatedArticleUrl("//example.org/a"))
    }
}
