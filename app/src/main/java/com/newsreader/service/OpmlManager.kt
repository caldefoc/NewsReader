package com.newsreader.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import org.xmlpull.v1.XmlSerializer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One `<outline>` carrying an `xmlUrl`, plus the category ancestry it was found under. */
data class OpmlFeed(
    val name: String,
    val url: String,
    val title: String? = null,
    val siteUrl: String? = null,
    val feedType: String? = null,
    val categoryPath: List<String> = emptyList()
)

/** One `<outline>` without an `xmlUrl`, i.e. one grouping level and the path it sits at. */
data class OpmlCategory(
    val name: String,
    val path: List<String> = emptyList()
)

/** Everything one OPML read produced, before any database effect. */
data class OpmlImport(
    val feeds: List<OpmlFeed> = emptyList(),
    val categories: List<OpmlCategory> = emptyList(),
    val truncated: Boolean = false
)

/** Outcome of one OPML import; every parsed entry is accounted for exactly once. */
data class OpmlImportResult(
    val imported: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val failures: List<String> = emptyList(),
    /** True when one document held more feeds or more categories than [OpmlManager.MAX_FEEDS]. */
    val truncated: Boolean = false
)

object OpmlManager {

    /**
     * Hard bound on feeds read from one document, and on categories it creates: no file may grow a
     * table without limit.
     */
    const val MAX_FEEDS = 2000

    private const val EXPORT_TITLE = "NewsReader Export"
    private const val FEED_TYPE = "rss"
    private const val TAG_OUTLINE = "outline"
    private const val ATTR_TEXT = "text"
    private const val ATTR_TITLE = "title"
    private const val ATTR_TYPE = "type"
    private const val ATTR_XML_URL = "xmlUrl"
    private const val ATTR_HTML_URL = "htmlUrl"

    /**
     * Reads the document behind [uri] and imports it. The only effect here is opening the stream:
     * parsing is the pure [parseOpml] and writing is the pure-input [importOpml] overload.
     *
     * Problems are thrown, never swallowed, so the caller cannot report success for a failed import.
     */
    suspend fun importOpml(context: Context, uri: Uri, repository: NewsRepository): OpmlImportResult {
        val parsed = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { inputStream -> parseOpml(inputStream) }
                ?: throw IOException("Unable to open the selected OPML file")
        }
        return importOpml(parsed, repository)
    }

    /**
     * Applies every parsed entry inside ONE repository transaction and reports the outcome: an entry
     * whose feed already exists is skipped, an entry with an unusable url fails with a reason, and the
     * remaining entries are inserted under a reused or newly created category. Categories the document
     * declares without any feed inside are created too, so an empty category survives the round trip.
     */
    suspend fun importOpml(parsed: OpmlImport, repository: NewsRepository): OpmlImportResult =
        withContext(Dispatchers.IO) {
            repository.withTransaction { applyImport(parsed, repository) }
        }

    private suspend fun applyImport(parsed: OpmlImport, repository: NewsRepository): OpmlImportResult {
        val categoryIdsByName = mutableMapOf<String, Long>()
        repository.getAllCategoriesSync().forEach { category -> categoryIdsByName[category.name] = category.id }
        val knownUrls = repository.getAllFeedsSync().mapTo(mutableSetOf()) { normalizeUrl(it.url) }

        // A category outline with no feeds is still part of the document, so the categories it declares
        // are created here, before the feeds run. Doing it first lets the feed branch reuse them by name,
        // which keeps exactly one row for a name that is declared standalone and also used as a feed's
        // parent. The schema has one flat category level, so a level that only ever groups other declared
        // categories (`News` over `News/Tech`) is flattened away just like a feed's path is. Declared
        // categories are bounded by MAX_FEEDS and hitting that bound reports truncation; a category the
        // feed branch has to create on demand shares the reuse map but not that counter, so one document
        // can still add roughly twice the bound across both paths.
        val groupedLevels = parsed.categories
            .mapNotNull { it.path.dropLast(1).takeIf { parent -> parent.isNotEmpty() } }
            .toSet()
        var categoriesCreated = 0
        var categoriesTruncated = false
        parsed.categories.forEach { entry ->
            val name = entry.name
            when {
                name.isBlank() || entry.path in groupedLevels || categoryIdsByName.containsKey(name) -> Unit
                categoriesCreated >= MAX_FEEDS -> categoriesTruncated = true
                else -> {
                    categoryIdsByName[name] = repository.insertCategory(Category(name = name))
                    categoriesCreated++
                }
            }
        }

        var imported = 0
        var skipped = 0
        val failures = mutableListOf<String>()

        parsed.feeds.forEachIndexed { index, entry ->
            val label = entry.name.ifBlank { entry.title.orEmpty() }.ifBlank { "entry ${index + 1}" }
            val url = validatedFeedUrl(entry.url)
            when {
                url == null -> failures.add("Invalid feed url for '$label': ${entry.url}")
                !knownUrls.add(normalizeUrl(url)) -> skipped++
                else -> {
                    // The schema keeps one flat category level, so the innermost outline name is the
                    // category a nested feed belongs to; parseOpml still reports the whole path.
                    val categoryName = entry.categoryPath.lastOrNull()?.takeIf { it.isNotBlank() }
                    val categoryId = categoryName?.let { name ->
                        categoryIdsByName[name] ?: repository.insertCategory(Category(name = name))
                            .also { categoryIdsByName[name] = it }
                    }
                    val stableName = (entry.title?.takeIf { it.isNotBlank() } ?: entry.name).ifBlank { url }
                    val displayName = entry.name.takeIf { it.isNotBlank() && it != stableName }.orEmpty()
                    repository.insertFeed(
                        Feed(
                            name = stableName,
                            url = url,
                            displayName = displayName,
                            categoryId = categoryId
                        )
                    )
                    imported++
                }
            }
        }
        return OpmlImportResult(
            imported = imported,
            skipped = skipped,
            failed = failures.size,
            failures = failures,
            truncated = parsed.truncated || categoriesTruncated
        )
    }

    /**
     * Namespace-aware OPML reader with no Android and no database dependency.
     *
     * Category state is a stack of open outlines: a closing `</outline>` removes only the level it
     * belongs to, so a feed inside a category does not end that category and later siblings keep their
     * ancestry. Outlines are read by depth, not by "first feed resets the category".
     */
    fun parseOpml(inputStream: InputStream): OpmlImport {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(inputStream, null)

        val feeds = mutableListOf<OpmlFeed>()
        val categoriesByPath = LinkedHashMap<List<String>, OpmlCategory>()
        val openOutlines = mutableListOf<OutlineLevel>()
        var truncated = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && !truncated) {
            when (eventType) {
                XmlPullParser.START_TAG -> if (parser.name == TAG_OUTLINE) {
                    val text = parser.getAttributeValue(null, ATTR_TEXT)
                    val title = parser.getAttributeValue(null, ATTR_TITLE)
                    val name = text ?: title ?: ""
                    // Exporters do write `xmlUrl=""` on container outlines: a blank value is absent, not
                    // a feed with a broken url, so such an outline keeps its children categorized.
                    val xmlUrl = parser.getAttributeValue(null, ATTR_XML_URL)?.takeIf { it.isNotBlank() }
                    val path = openOutlines.filter { it.isCategory }.map { it.name }

                    val isCategory = xmlUrl == null && name.isNotBlank()
                    if (xmlUrl != null) {
                        // Any outline with an xmlUrl is a feed: rss, atom, and untyped exports alike.
                        if (feeds.size >= MAX_FEEDS) {
                            truncated = true
                        } else {
                            feeds.add(
                                OpmlFeed(
                                    name = name,
                                    url = xmlUrl,
                                    title = title,
                                    siteUrl = parser.getAttributeValue(null, ATTR_HTML_URL),
                                    feedType = parser.getAttributeValue(null, ATTR_TYPE),
                                    categoryPath = path
                                )
                            )
                        }
                    } else if (isCategory) {
                        val categoryPath = path + name
                        if (!categoriesByPath.containsKey(categoryPath)) {
                            categoriesByPath[categoryPath] = OpmlCategory(name = name, path = categoryPath)
                        }
                    }
                    openOutlines.add(OutlineLevel(name = name, isCategory = isCategory))
                }

                XmlPullParser.END_TAG -> if (parser.name == TAG_OUTLINE && openOutlines.isNotEmpty()) {
                    openOutlines.removeAt(openOutlines.size - 1)
                }
            }
            if (!truncated) {
                eventType = parser.next()
            }
        }

        return OpmlImport(feeds, categoriesByPath.values.toList(), truncated)
    }

    /**
     * Writes an OPML 2.0 document through `XmlPullParserFactory`'s serializer, which escapes every
     * attribute it is handed: a name such as `Tom & Jerry` leaves here as `Tom &amp; Jerry` and can be
     * read back instead of corrupting the document.
     */
    fun writeOpml(outputStream: OutputStream, feeds: List<Feed>, categories: List<Category>) {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val serializer = factory.newSerializer()
        serializer.setOutput(outputStream, "UTF-8")

        val feedsByCategory = feeds.groupBy { it.categoryId }

        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, "opml")
        serializer.attribute(null, "version", "2.0")

        serializer.text("\n  ")
        serializer.startTag(null, "head")
        serializer.text("\n    ")
        serializer.startTag(null, "title")
        serializer.text(EXPORT_TITLE)
        serializer.endTag(null, "title")
        serializer.text("\n    ")
        serializer.startTag(null, "dateCreated")
        serializer.text(SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(Date()))
        serializer.endTag(null, "dateCreated")
        serializer.text("\n  ")
        serializer.endTag(null, "head")

        serializer.text("\n  ")
        serializer.startTag(null, "body")
        categories.forEach { category ->
            serializer.text("\n    ")
            serializer.startTag(null, TAG_OUTLINE)
            serializer.attribute(null, ATTR_TEXT, category.name)
            serializer.attribute(null, ATTR_TITLE, category.name)
            // An empty category is still a category: it is exported with no child outlines.
            feedsByCategory[category.id]?.forEach { feed ->
                serializer.text("\n      ")
                writeFeedOutline(serializer, feed)
            }
            serializer.text("\n    ")
            serializer.endTag(null, TAG_OUTLINE)
        }
        feedsByCategory[null]?.forEach { feed ->
            serializer.text("\n    ")
            writeFeedOutline(serializer, feed)
        }
        serializer.text("\n  ")
        serializer.endTag(null, "body")

        serializer.text("\n")
        serializer.endTag(null, "opml")
        serializer.endDocument()
        serializer.flush()
    }

    private fun writeFeedOutline(serializer: XmlSerializer, feed: Feed) {
        serializer.startTag(null, TAG_OUTLINE)
        // `text` is what the user sees today, `title` is the stable name the feed was added with.
        serializer.attribute(null, ATTR_TEXT, feed.getEffectiveDisplayName())
        serializer.attribute(null, ATTR_TITLE, feed.name)
        serializer.attribute(null, ATTR_TYPE, FEED_TYPE)
        serializer.attribute(null, ATTR_XML_URL, feed.url)
        // No htmlUrl: the schema keeps no site/homepage column, and exporting one is a Stage 5 question.
        serializer.endTag(null, TAG_OUTLINE)
    }

    /**
     * One line for Settings: counts first, then the cap note when the document was cut, then the first
     * reason anything was rejected. The note says "entries" because either feeds or categories can be
     * the thing that hit the bound.
     */
    fun formatImportSummary(result: OpmlImportResult): String {
        val summary = "Imported ${result.imported}, skipped ${result.skipped}, failed ${result.failed}"
        val withCap = if (result.truncated) "$summary. Stopped after $MAX_FEEDS entries" else summary
        return result.failures.firstOrNull()?.let { "$withCap. $it" } ?: withCap
    }

    /**
     * Public export writes to the shared Downloads directory and returns the path, or null on failure.
     * A write that breaks half way leaves a document the user could pick as an import source, so the
     * file this call created is removed before null is reported.
     */
    suspend fun exportOpml(feeds: List<Feed>, categories: List<Category>): String? =
        withContext(Dispatchers.IO) {
            // Recorded as soon as the file has been opened, so a failure can only delete a document this
            // call created; anything else in Downloads is left alone.
            var created: File? = null
            try {
                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                )
                if (!downloadsDir.exists()) {
                    downloadsDir.mkdirs()
                }

                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(downloadsDir, "newsreader_export_$stamp.opml")

                val outputStream = FileOutputStream(file)
                created = file
                outputStream.use { writeOpml(it, feeds, categories) }

                Log.d("OpmlManager", "OPML exported to: ${file.absolutePath}")
                file.absolutePath
            } catch (e: Exception) {
                Log.e("OpmlManager", "Error exporting OPML", e)
                created?.let { file -> runCatching { file.delete() } }
                null
            }
        }

    /**
     * Only absolute http(s) urls may become feeds: `ftp:`, `file:`, `javascript:` and relatives are
     * rejected before any write happens.
     */
    // TODO(Task 5.1): replace this local check with the shared data/remote/FeedUrlPolicy that Task 5.1
    //  extracts, so fetching and importing apply exactly the same rules.
    private fun validatedFeedUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val scheme = runCatching { URI(trimmed).scheme?.lowercase(Locale.US) }.getOrNull() ?: return null
        return if (scheme == "http" || scheme == "https") trimmed else null
    }

    /**
     * Canonical form used for duplicate checks only: scheme and host lower-cased, default port and one
     * trailing slash dropped, userinfo kept because `alice@host` and `bob@host` are different feeds.
     * Stored urls keep the spelling the document used.
     */
    private fun normalizeUrl(rawUrl: String): String = runCatching {
        val trimmed = rawUrl.trim()
        val uri = URI(trimmed)
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return trimmed
        val host = uri.host?.lowercase(Locale.US) ?: return trimmed
        val port = uri.port
        val keepsPort = port != -1 && !(scheme == "http" && port == 80) && !(scheme == "https" && port == 443)
        val rawPath = uri.rawPath.orEmpty()
        val path = when {
            rawPath.length > 1 && rawPath.endsWith("/") -> rawPath.substring(0, rawPath.length - 1)
            rawPath == "/" -> ""
            else -> rawPath
        }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
        "$scheme://$userInfo$host${if (keepsPort) ":$port" else ""}$path$query$fragment"
    }.getOrElse { rawUrl.trim() }

    /** One open `<outline>`: its name and whether it groups feeds rather than being one. */
    private class OutlineLevel(val name: String, val isCategory: Boolean)
}
