package com.newsreader.service.reader

import org.jsoup.Jsoup
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Reader-only policy: unlike feed transport, article URLs must never carry credentials. */
object HtmlSanitizer {
    // A character ceiling also bounds legacy persisted content before entering the HTML parser.
    private const val MAX_RENDER_CHARACTERS = 5 * 1024 * 1024
    // Reader-only legacy boundary, checked before URI parsing/decoding or reference resolution.
    private const val MAX_URL_CHARACTERS = 64 * 1024
    private const val TOO_LARGE_HTML = "<p>Article content is too large to display safely. Open it in your browser instead.</p>"
    private val literalPercent = Regex("%(?![0-9a-fA-F]{2})")
    private val structural = Safelist()
        .addTags("p", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "li", "dl", "dt", "dd", "strong", "b", "em", "i", "u", "s",
            "sub", "sup", "blockquote", "pre", "code", "table", "caption", "thead",
            "tbody", "tfoot", "tr", "th", "td", "img", "a")
        .addAttributes(":all", "id", "title")
        .addAttributes("a", "href")
        .addAttributes("img", "src", "alt")
        .addAttributes("ol", "start")
        .addAttributes("th", "colspan", "rowspan", "scope")
        .addAttributes("td", "colspan", "rowspan")

    fun sanitize(html: String, articleLink: String?): String {
        if (html.length > MAX_RENDER_CHARACTERS) return TOO_LARGE_HTML
        if (html.isEmpty()) return ""
        val originalBase = validatedArticleUrl(articleLink)
        // Never give jsoup a base: only the original article link may resolve references.
        val document = Jsoup.parseBodyFragment(html)
        document.select("script,style,form,input,button,select,option,optgroup,textarea,fieldset,legend," +
            "datalist,output,iframe,frame,frameset,object,embed,applet,svg,math,base,meta,link," +
            "template,noscript,canvas,audio,video,source,track,title").remove()
        val clean = Cleaner(structural).clean(document)
        // Charge the entire input up front; never reclaim budget for removed/shrinking values.
        var remainingCharacters = MAX_RENDER_CHARACTERS - html.length
        clean.select("a[href],img[src]").forEach { element ->
            val attribute = if (element.tagName() == "a") "href" else "src"
            val reference = element.attr(attribute)
            val resolved = resolveReference(reference, originalBase)
            if (resolved == null) {
                element.removeAttr(attribute)
            } else {
                // Each candidate is URL-bounded; stop before retaining aggregate expanded values.
                val growth = (resolved.length - reference.length).coerceAtLeast(0)
                if (growth > remainingCharacters) return TOO_LARGE_HTML
                remainingCharacters -= growth
                element.attr(attribute, resolved)
            }
        }
        clean.outputSettings().prettyPrint(false)
        return clean.body().html()
    }

    fun validatedArticleUrl(url: String?): String? {
        if (url.isNullOrEmpty() || url.length > MAX_URL_CHARACTERS || hasForbiddenCharacters(url)) return null
        return try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "https" && scheme != "http") return null
            if (uri.isOpaque || uri.rawAuthority.isNullOrEmpty() || uri.host.isNullOrEmpty() ||
                uri.rawUserInfo != null || uri.port < -1 || uri.port == 0 || uri.port > 65535 ||
                uri.rawAuthority.endsWith(":")) return null
            // Keep encoded path/query/fragment intact; normalize only the scheme.
            scheme + url.substring(url.indexOf(':'))
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.net.URISyntaxException) {
            null
        }
    }

    private fun resolveReference(reference: String, base: String?): String? {
        if (reference.isEmpty() || reference.length > MAX_URL_CHARACTERS || hasForbiddenCharacters(reference)) return null
        return try {
            val uri = URI(reference)
            if (uri.isAbsolute) return validatedArticleUrl(reference)
            // Reject malformed network authorities before URI.resolve can reinterpret them as paths.
            if (reference.startsWith("//") && validatedArticleUrl("https:$reference") == null) return null
            if (base == null) return null
            // URI.resolve treats a query-only reference as a directory on some Java versions.
            val resolved = when {
                reference.startsWith("#") -> base.substringBefore('#') + reference
                reference.startsWith("?") -> base.substringBefore('#').substringBefore('?') + reference
                else -> URI(base).resolve(uri).toString()
            }
            validatedArticleUrl(resolved)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.net.URISyntaxException) {
            null
        }
    }

    private fun hasForbiddenCharacters(value: String): Boolean {
        var decoded = value
        // Fail closed on excessive nesting instead of doing quadratic work on hostile escapes.
        repeat(8) {
            if (decoded.any { it.isISOControl() || it == '\\' }) return true
            // Decode UTF-8 rather than treating continuation bytes as control characters.
            // Preserve literal plus/percent signs: this is validation, not form decoding.
            val escaped = literalPercent.replace(decoded.replace("+", "%2B"), "%25")
            val next = URLDecoder.decode(escaped, "UTF-8")
            if (next == decoded) return false
            decoded = next
        }
        return true
    }
}
