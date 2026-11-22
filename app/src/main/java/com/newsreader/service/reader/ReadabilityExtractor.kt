package com.newsreader.service.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** The sanitized output of reader extraction. [html] is the only payload safe to store or render. */
data class ReaderDocument(
    val title: String,
    val byline: String,
    val html: String
)

/**
 * Extracts the readable body of a full article page and returns it sanitized.
 *
 * The original HTML is never handed onward: title/byline are reduced to plain text, boilerplate is
 * removed, and the selected content root is passed through [HtmlSanitizer], whose allowlist is the
 * single gate for tags/attributes and for relative URL resolution. Anything that cannot be reduced to
 * a non-empty sanitized fragment returns null, letting the caller fall back to summary/description.
 */
object ReadabilityExtractor {

    private const val MAX_INPUT_CHARACTERS = 5 * 1024 * 1024
    private const val MAX_TITLE_CHARACTERS = 512
    private const val MAX_BYLINE_CHARACTERS = 256

    /** Ordered from most explicit article container to generic fallbacks. */
    private val CONTENT_SELECTORS = listOf(
        "article", "main", "[role=main]", "[itemprop=articleBody]",
        ".article-body", ".articleBody", ".post-content", ".entry-content",
        "#article-body", "#content", ".content", ".post"
    )

    private val BYLINE_SELECTORS = listOf(
        "meta[name=\"author\"]", "meta[property=\"article:author\"]", "[rel=author]",
        ".byline", ".author", ".article-author", "[itemprop=author]"
    )

    /** Page-level elements that are never article text; removed before picking a root. */
    private val BOILERPLATE =
        "script,style,iframe,frame,frameset,object,embed,applet,svg,math,base,meta,link," +
            "template,noscript,canvas,audio,video,source,track,title,form,input,button,select," +
            "option,optgroup,textarea,fieldset,legend,datalist,output"

    /** Chrome that may sit inside the chosen root (an article's own header/footer/nav). */
    private val ROOT_BOILERPLATE = "nav,aside,footer,header,script,style,iframe,form,noscript"

    fun extract(html: String, baseUrl: String?): ReaderDocument? {
        if (html.isBlank() || html.length > MAX_INPUT_CHARACTERS) return null
        val document = Jsoup.parse(html)
        // Title/byline sources include <title> and <meta>, which the boilerplate pass removes, so read
        // them first.
        val title = titleOf(document)
        val byline = bylineOf(document)
        document.select(BOILERPLATE).remove()

        val root = contentRoot(document) ?: return null
        root.select(ROOT_BOILERPLATE).remove()
        val candidate = root.html()
        if (candidate.isBlank()) return null

        val safeHtml = HtmlSanitizer.sanitize(candidate, baseUrl)
        if (safeHtml.isBlank()) return null
        return ReaderDocument(title = title, byline = byline, html = safeHtml)
    }

    private fun titleOf(document: Document): String = sequenceOf(
        document.selectFirst("meta[property=\"og:title\"]")?.attr("content"),
        document.selectFirst("meta[name=\"twitter:title\"]")?.attr("content"),
        document.selectFirst("h1")?.text(),
        document.title()
    ).firstOrNull { !it.isNullOrBlank() }
        ?.trim()
        ?.take(MAX_TITLE_CHARACTERS)
        .orEmpty()

    private fun bylineOf(document: Document): String {
        for (selector in BYLINE_SELECTORS) {
            val element = document.selectFirst(selector) ?: continue
            val value = element.attr("content").ifBlank { element.text() }.trim()
            if (value.isNotEmpty()) return value.take(MAX_BYLINE_CHARACTERS)
        }
        return ""
    }

    private fun contentRoot(document: Document): Element? {
        val best = CONTENT_SELECTORS
            .flatMap { document.select(it) }
            .maxByOrNull { it.text().length }
        if (best != null && best.text().isNotBlank()) return best
        return document.body()?.takeIf { it.text().isNotBlank() }
    }
}
