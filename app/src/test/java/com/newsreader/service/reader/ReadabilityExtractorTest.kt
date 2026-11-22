package com.newsreader.service.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Behavioural tests for [ReadabilityExtractor]; the sanitizer's own policy is covered separately. */
class ReadabilityExtractorTest {

    @Test
    fun prefersArticleRootAndExtractsPlainTitleAndByline() {
        val html = """
            <html><head>
                <title>Document title</title>
                <meta name="author" content="Jane Doe">
            </head><body>
                <nav>NAVIGATION</nav>
                <article>
                    <h1>Headline</h1>
                    <p>Body text</p>
                    <script>BAD</script>
                </article>
                <footer>FOOTER</footer>
            </body></html>
        """.trimIndent()

        val document = ReadabilityExtractor.extract(html, "https://example.com/article")!!

        assertEquals("Headline", document.title)
        assertEquals("Jane Doe", document.byline)
        assertTrue(document.html.contains("Body text"))
        assertFalse("Page chrome must not leak into the reader body", document.html.contains("NAVIGATION"))
        assertFalse(document.html.contains("FOOTER"))
        assertFalse(document.html.contains("BAD"))
    }

    @Test
    fun stripsScriptsStylesFramesAndUnsafeAttributes() {
        val html = """
            <article>
                <p onclick="evil()">Safe paragraph</p>
                <a href="javascript:evil()">link</a>
                <img src="/x.png" onerror="evil()">
                <iframe src="https://evil.example/frame">frame</iframe>
                <style>.x{}</style>
            </article>
        """.trimIndent()

        val document = ReadabilityExtractor.extract(html, "https://example.com/dir/page")!!

        assertTrue(document.html.contains("Safe paragraph"))
        assertFalse(document.html.contains("onclick"))
        assertFalse(document.html.contains("onerror"))
        assertFalse(document.html.contains("javascript:"))
        assertFalse(document.html.contains("<iframe"))
        assertFalse(document.html.contains("<style"))
        // Relative resources are resolved against the article URL by the sanitizer.
        assertTrue(document.html.contains("https://example.com/x.png"))
    }

    @Test
    fun fallsBackToBodyWhenThereIsNoSemanticContainer() {
        val document = ReadabilityExtractor.extract(
            "<html><body><div><p>Only body content</p></div></body></html>",
            null
        )

        assertNotNull(document)
        assertTrue(document!!.html.contains("Only body content"))
        assertEquals("", document.byline)
    }

    @Test
    fun returnsNullWhenThereIsNothingReadable() {
        assertNull(ReadabilityExtractor.extract("", "https://example.com"))
        assertNull(ReadabilityExtractor.extract("   ", "https://example.com"))
        assertNull(ReadabilityExtractor.extract("<html><body>   </body></html>", "https://example.com"))
        assertNull(ReadabilityExtractor.extract("<html><body><script>only</script></body></html>", "https://example.com"))
    }
}
