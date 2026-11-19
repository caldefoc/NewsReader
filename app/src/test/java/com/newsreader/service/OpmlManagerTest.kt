package com.newsreader.service

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * OPML is the only lossless interchange the app offers, so every branch of the plan's bullet list is
 * pinned here: the pure `parseOpml`/`writeOpml` functions must round-trip hierarchy and special
 * characters without touching Android effects, and the import layer must dedupe, validate, and write
 * atomically while reporting imported/skipped/failed counts.
 */
@RunWith(RobolectricTestRunner::class)
class OpmlManagerTest {

    private lateinit var context: Context
    private lateinit var database: NewsReaderDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        unmockkAll()
        database.close()
    }

    private fun repositoryWith(db: NewsReaderDatabase = database, feedDao: FeedDao = db.feedDao()) =
        NewsRepository(db.categoryDao(), feedDao, db.articleDao(), db)

    private fun stream(xml: String): InputStream =
        ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))

    private fun writeToString(feeds: List<Feed>, categories: List<Category>): String {
        val output = ByteArrayOutputStream()
        OpmlManager.writeOpml(output, feeds, categories)
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    private fun parseOf(xml: String): OpmlImport = OpmlManager.parseOpml(stream(xml))

    // ------------------------------------------------------------------ parse: hierarchy

    @Test
    fun parseOpmlKeepsCategoryPathForNestedOutlines() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0"><head><title>Nested</title></head><body>
              <outline text="News">
                <outline text="Tech">
                  <outline type="rss" text="Ars" xmlUrl="https://arstechnica.com/feed"/>
                </outline>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals("Ars", parsed.feeds[0].name)
        assertEquals(listOf("News", "Tech"), parsed.feeds[0].categoryPath)
    }

    @Test
    fun parseOpmlKeepsCategoryForSiblingFeedsAfterClosedFeedOutline() {
        val xml = """
            <opml version="2.0"><head><title>Siblings</title></head><body>
              <outline text="Tech">
                <outline type="rss" text="First" xmlUrl="https://a.example.com/feed"/>
                <outline type="rss" text="Second" xmlUrl="https://b.example.com/feed"/>
              </outline>
              <outline text="Music">
                <outline type="rss" text="Third" xmlUrl="https://c.example.com/feed"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(listOf("Tech", "Tech", "Music"), parsed.feeds.map { it.categoryPath.lastOrNull() })
        assertEquals(listOf("First", "Second", "Third"), parsed.feeds.map { it.name })
    }

    @Test
    fun parseOpmlPopsCategoryAtItsOwnDepthOnly() {
        val xml = """
            <opml version="2.0"><head><title>Deep</title></head><body>
              <outline text="News">
                <outline text="Tech">
                  <outline type="rss" text="Inside" xmlUrl="https://inside.example.com/feed"/>
                </outline>
                <outline type="rss" text="StillNews" xmlUrl="https://news.example.com/feed"/>
              </outline>
              <outline type="rss" text="TopLevel" xmlUrl="https://top.example.com/feed"/>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(listOf("News", "Tech"), parsed.feeds[0].categoryPath)
        assertEquals(listOf("News"), parsed.feeds[1].categoryPath)
        assertEquals(emptyList<String>(), parsed.feeds[2].categoryPath)
    }

    @Test
    fun parseOpmlRecordsUncategorizedFeedsWithEmptyPath() {
        val xml = """
            <opml version="2.0"><head><title>Flat</title></head><body>
              <outline type="rss" text="Blog" xmlUrl="https://blog.example.com/feed"/>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals(emptyList<String>(), parsed.feeds[0].categoryPath)
    }

    @Test
    fun parseOpmlTreatsOutlineWithoutXmlUrlAsCategory() {
        val xml = """
            <opml version="2.0"><head><title>Cats</title></head><body>
              <outline text="Empty"></outline>
              <outline title="ByTitleOnly"><outline type="rss" text="F" xmlUrl="https://f.example.com"/></outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertTrue(parsed.categories.map { it.name }.containsAll(listOf("Empty", "ByTitleOnly")))
        assertEquals(listOf("ByTitleOnly"), parsed.feeds[0].categoryPath)
    }

    @Test
    fun parseOpmlTreatsBlankXmlUrlAsCategoryNotFeed() {
        // Real-world exporters put an empty xmlUrl on container outlines; such an outline is a category.
        val xml = """
            <opml version="2.0"><head><title>Blank</title></head><body>
              <outline text="News" xmlUrl="">
                <outline type="rss" text="Ars" xmlUrl="https://ars.example.com/feed"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals("Ars", parsed.feeds[0].name)
        assertEquals(listOf("News"), parsed.feeds[0].categoryPath)
        assertTrue(parsed.categories.map { it.name }.contains("News"))
    }

    // ------------------------------------------------------------------ parse: feed typing

    @Test
    fun parseOpmlAcceptsAtomFeedOutline() {
        val xml = """
            <opml version="2.0"><head><title>Atom</title></head><body>
              <outline text="Blogs">
                <outline type="atom" text="XKCD" xmlUrl="https://xkcd.com/atom.xml" htmlUrl="https://xkcd.com"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals("atom", parsed.feeds[0].feedType)
        assertEquals("https://xkcd.com", parsed.feeds[0].siteUrl)
        assertEquals("https://xkcd.com/atom.xml", parsed.feeds[0].url)
    }

    @Test
    fun parseOpmlTreatsUntypedOutlineWithXmlUrlAsFeed() {
        val xml = """
            <opml version="2.0"><head><title>Untyped</title></head><body>
              <outline text="No Type" xmlUrl="https://no-type.example.com/feed"/>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals("https://no-type.example.com/feed", parsed.feeds[0].url)
        assertNull(parsed.feeds[0].feedType)
    }

    @Test
    fun parseOpmlPrefersTextAndFallsBackToTitle() {
        val xml = """
            <opml version="2.0"><head><title>Names</title></head><body>
              <outline type="rss" text="Display" title="Stable" xmlUrl="https://both.example.com/feed"/>
              <outline type="rss" title="TitleOnly" xmlUrl="https://title-only.example.com/feed"/>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals("Display", parsed.feeds[0].name)
        assertEquals("Stable", parsed.feeds[0].title)
        assertEquals("TitleOnly", parsed.feeds[1].name)
        assertEquals("TitleOnly", parsed.feeds[1].title)
    }

    @Test
    fun parseOpmlReadsAttributesFromNamespaceAwareDocument() {
        val xml = """
            <opml xmlns="http://opml.org/spec2" version="2.0"><head><title>NS</title></head><body>
              <outline text="News">
                <outline type="rss" text="NsFeed" xmlUrl="https://ns.example.com/feed"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals("NsFeed", parsed.feeds[0].name)
        assertEquals(listOf("News"), parsed.feeds[0].categoryPath)
    }

    @Test
    fun parseOpmlDeduplicatesRepeatedCategoryNameAtTheSamePath() {
        val xml = """
            <opml version="2.0"><head><title>Dupes</title></head><body>
              <outline text="Tech">
                <outline type="rss" text="First" xmlUrl="https://first.example.com/feed"/>
              </outline>
              <outline text="Tech">
                <outline type="rss" text="Second" xmlUrl="https://second.example.com/feed"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val parsed = parseOf(xml)

        assertEquals(2, parsed.feeds.size)
        assertEquals(
            "one outline per distinct category path, not per occurrence",
            listOf(OpmlCategory(name = "Tech", path = listOf("Tech"))),
            parsed.categories
        )
    }

    @Test
    fun parseOpmlStopsAtFeedCapAndMarksTruncation() {
        val feeds = (1..(OpmlManager.MAX_FEEDS + 5)).joinToString("\n") { index ->
            """    <outline type="rss" text="Feed $index" xmlUrl="https://example.com/feed-$index.xml"/>"""
        }
        val xml = "<opml version=\"2.0\"><head><title>Bulk</title></head><body>\n$feeds\n</body></opml>"

        val parsed = parseOf(xml)

        assertEquals(OpmlManager.MAX_FEEDS, parsed.feeds.size)
        assertTrue(parsed.truncated)
    }

    @Test
    fun parseOpmlDoesNotMarkTruncationBelowTheCap() {
        val feeds = (1..20).joinToString("\n") { index ->
            """    <outline type="rss" text="Feed $index" xmlUrl="https://example.com/feed-$index.xml"/>"""
        }
        val xml = "<opml version=\"2.0\"><head><title>Small</title></head><body>\n$feeds\n</body></opml>"

        val parsed = parseOf(xml)

        assertEquals(20, parsed.feeds.size)
        assertFalse(parsed.truncated)
    }

    // ------------------------------------------------------------------ write: escaping

    @Test
    fun writeOpmlEscapesAmpersandInsteadOfEmittingInvalidXml() {
        val xml = writeToString(
            feeds = listOf(Feed(id = 1, name = "Tom & Jerry", url = "https://example.com/t&j.xml")),
            categories = emptyList()
        )

        assertTrue("ampersand must be escaped as &amp;: $xml", xml.contains("&amp;"))
        assertFalse("raw unescaped name leaked into the document", xml.contains("Tom & Jerry"))
    }

    @Test
    fun writeOpmlEscapesMarkupAndAmpersandAndReadsQuotesBack() {
        val xml = writeToString(
            feeds = listOf(
                Feed(
                    id = 1,
                    name = "He said \"hi\" <b>&</b>",
                    url = "https://example.com/feed?x=1&y=2"
                )
            ),
            categories = emptyList()
        )

        assertFalse("markup must not survive raw", xml.contains("<b>"))
        assertTrue("ampersand must be escaped", xml.contains("&amp;"))
        // Whatever quoting the serializer picks, the document has to read back with the exact values.
        val parsed = parseOf(xml).feeds.single()
        assertEquals("He said \"hi\" <b>&</b>", parsed.name)
        assertEquals("https://example.com/feed?x=1&y=2", parsed.url)
    }

    @Test
    fun writeOpmlRoundTripsSpecialCharactersAndNonAsciiNames() {
        val names = listOf(
            "Tom & Jerry",
            "Quoted \"Feed\" Name",
            "Angle <b> & Tag",
            "Café Müller",
            "新闻阅读器"
        )
        val feeds = names.mapIndexed { index, name ->
            Feed(id = (index + 1).toLong(), name = name, url = "https://example.com/feed-$index.xml")
        }

        val parsed = parseOf(writeToString(feeds, emptyList()))

        assertEquals(names, parsed.feeds.map { it.name })
        assertEquals(names, parsed.feeds.map { it.title })
    }

    // ------------------------------------------------------------------ write: structure

    @Test
    fun writeOpmlProducesWellFormedDocumentWithHeadAndBody() {
        val xml = writeToString(emptyList(), emptyList())

        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("<opml"))
        // The serializer chooses its own attribute quoting, so only the value is pinned here.
        assertTrue(Regex("version\\s*=\\s*[\"']2\\.0[\"']").containsMatchIn(xml))
        assertTrue(xml.contains("<head>"))
        assertTrue(xml.contains("<dateCreated>"))
        assertTrue(xml.contains("<body>"))
        assertFalse(xml.contains("xmlUrl="))

        // A document that cannot be parsed back is not an export.
        val parsed = parseOf(xml)
        assertTrue(parsed.feeds.isEmpty())
    }

    @Test
    fun writeOpmlUsesDisplayNameAsTextAndStableNameAsTitle() {
        val xml = writeToString(
            feeds = listOf(
                Feed(
                    id = 1,
                    name = "Ars Technica: Engineering",
                    displayName = "Ars",
                    url = "https://arstechnica.com/feed"
                )
            ),
            categories = emptyList()
        )
        val parsed = parseOf(xml)

        assertEquals("Ars", parsed.feeds[0].name)
        assertEquals("Ars Technica: Engineering", parsed.feeds[0].title)
        assertEquals("https://arstechnica.com/feed", parsed.feeds[0].url)
        assertEquals("rss", parsed.feeds[0].feedType)
    }

    @Test
    fun writeOpmlEmitsUncategorizedFeedsDirectlyUnderBody() {
        val xml = writeToString(
            feeds = listOf(Feed(id = 1, name = "Blog", url = "https://blog.example.com/feed")),
            categories = emptyList()
        )
        val parsed = parseOf(xml)

        assertEquals(1, parsed.feeds.size)
        assertEquals(emptyList<String>(), parsed.feeds[0].categoryPath)
    }

    @Test
    fun writeOpmlEmitsEmptyCategoriesAsOutlinesWithoutFeeds() {
        val xml = writeToString(emptyList(), listOf(Category(id = 1, name = "Empty")))

        val parsed = parseOf(xml)

        assertTrue(parsed.categories.map { it.name }.contains("Empty"))
        assertTrue(parsed.feeds.isEmpty())
    }

    @Test
    fun writeOpmlThenParseOpmlRoundTripsCategoriesAndFeeds() {
        val categories = listOf(Category(id = 1, name = "Tech"), Category(id = 2, name = "Music"))
        val feeds = listOf(
            Feed(id = 1, name = "Ars Technica", url = "https://arstechnica.com/rss", categoryId = 1),
            Feed(id = 2, name = "TechCrunch", url = "https://techcrunch.com/rss", categoryId = 1),
            Feed(id = 3, name = "Pitchfork", url = "https://pitchfork.com/rss", categoryId = 2),
            Feed(id = 4, name = "Loose Blog", url = "https://loose.example.com/rss")
        )

        val parsed = parseOf(writeToString(feeds, categories))

        assertEquals(4, parsed.feeds.size)
        assertEquals(
            listOf(listOf("Tech"), listOf("Tech"), listOf("Music"), emptyList()),
            parsed.feeds.map { it.categoryPath }
        )
        assertEquals(feeds.map { it.name }, parsed.feeds.map { it.name })
    }

    // ------------------------------------------------------------------ import: counts, dedupe, validation

    private fun singleFeedDocument(
        url: String,
        name: String = "Feed",
        title: String? = null,
        categoryPath: List<String> = emptyList()
    ) = OpmlImport(
        feeds = listOf(
            OpmlFeed(
                name = name,
                title = title,
                url = url,
                feedType = "rss",
                categoryPath = categoryPath
            )
        ),
        // Mirrors parseOpml: one declared category per outline level, each carrying its own path.
        categories = categoryPath.mapIndexed { index, categoryName ->
            OpmlCategory(name = categoryName, path = categoryPath.subList(0, index + 1).toList())
        }
    )

    @Test
    fun importNormalizesStorageAndSkipsLegacyAndDocumentVariants() = runBlocking {
        database.feedDao().insertFeed(Feed(name = "Legacy", url = "HTTPS://Example.COM:443/feed/#old"))
        database.feedDao().insertFeed(Feed(name = "Broken legacy", url = "https:///broken"))
        val result = OpmlManager.importOpml(OpmlImport(feeds = listOf(
            OpmlFeed("Duplicate", "https://example.com/feed"),
            OpmlFeed("New", " HTTPS://User:pw@Other.COM:443/a/../feed/?token=x/#fragment "),
            OpmlFeed("Repeated", "https://User:pw@other.com/feed?token=x/"),
            OpmlFeed("Other query", "https://User:pw@other.com/feed?token=x"),
            OpmlFeed("LAN", "http://192.168.1.2/rss")
        )), repositoryWith())
        assertEquals(3, result.imported)
        assertEquals(2, result.skipped)
        assertEquals(0, result.failed)
        assertEquals("https://User:pw@other.com/feed/?token=x/",
            database.feedDao().getAllFeedsSync().single { it.name == "New" }.url)
    }

    @Test
    fun importRoundTripPreservesQueryBytesOrderAndFetchSlashIdentity() = runBlocking {
        val urls = listOf(
            "https://example.com/feed/?token=a%2Fb&token=c+z",
            "https://example.com/feed?token=c+z&token=a%2Fb",
            "https://example.com/feed?token=a%2Fb&token=c%20z",
            "https://example.com/feed?token=a%2Fb&token=c+z/"
        )
        val feeds = urls.mapIndexed { index, url -> Feed(name = "Feed $index", url = url) } +
            Feed(name = "Duplicate", url = "HTTPS://Example.COM:443/feed?token=a%2Fb&token=c+z#ignored")
        val result = OpmlManager.importOpml(parseOf(writeToString(feeds, emptyList())), repositoryWith())
        assertEquals(4, result.imported)
        assertEquals(1, result.skipped)
        assertEquals(0, result.failed)
        val stored = database.feedDao().getAllFeedsSync().sortedBy { it.id }
        assertEquals(urls, stored.map { it.url })
        assertEquals(urls, parseOf(writeToString(stored, emptyList())).feeds.map { it.url })
        val repeated = OpmlManager.importOpml(parseOf(writeToString(stored, emptyList())), repositoryWith())
        assertEquals(0, repeated.imported)
        assertEquals(4, repeated.skipped)
        assertEquals(0, repeated.failed)
    }

    @Test
    fun importRejectsHostlessAndUnsafeAddressesWithoutLeakingUrls() = runBlocking {
        val invalid = listOf("https:///secret", "https://", "https://?token=secret", "file:///secret", "javascript:secret", "not a url")
        val result = OpmlManager.importOpml(OpmlImport(feeds = invalid.map {
            OpmlFeed("Invalid", it, categoryPath = listOf("Not created"))
        }), repositoryWith())
        assertEquals(0, result.imported)
        assertEquals(invalid.size, result.failed)
        assertTrue(result.failures.none { it.contains("secret") })
        assertTrue(database.feedDao().getAllFeedsSync().isEmpty())
        assertTrue(database.categoryDao().getAllCategoriesSync().isEmpty())
    }

    @Test
    fun importReportsImportedSkippedAndFailedCounts() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "Good", url = "https://good.example.com/feed"),
                OpmlFeed(name = "Broken", url = "ftp://bad.example.com/feed"),
                OpmlFeed(name = "Script", url = "javascript:alert(1)")
            )
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(1, result.imported)
        assertEquals(0, result.skipped)
        assertEquals(2, result.failed)
        assertEquals(2, result.failures.size)
        assertEquals(1, database.feedDao().getAllFeedsSync().size)
    }

    @Test
    fun importSkipsFeedWhoseUrlAlreadyExists() = runBlocking {
        val repository = repositoryWith()
        database.feedDao()
            .insertFeed(Feed(id = 7, name = "Existing", url = "https://existing.example.com/feed"))

        val result = OpmlManager.importOpml(singleFeedDocument("https://existing.example.com/feed"), repository)

        assertEquals(0, result.imported)
        assertEquals(1, result.skipped)
        assertEquals(0, result.failed)
        assertEquals(1, database.feedDao().getAllFeedsSync().size)
    }

    @Test
    fun importMatchesExistingFeedIgnoringCasePortAndTrailingSlash() = runBlocking {
        val repository = repositoryWith()
        database.feedDao()
            .insertFeed(Feed(id = 7, name = "Existing", url = "https://example.com/feed"))

        val result = OpmlManager.importOpml(singleFeedDocument("HTTPS://Example.COM:443/feed/"), repository)

        assertEquals(0, result.imported)
        assertEquals(1, result.skipped)
        assertEquals(1, database.feedDao().getAllFeedsSync().size)
    }

    @Test
    fun importKeepsFeedsThatDifferOnlyByUserInfo() = runBlocking {
        // Credentialed endpoints are distinct feeds: dropping the userinfo silently loses them.
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "Alice", url = "http://alice@example.com/feed"),
                OpmlFeed(name = "Bob", url = "http://bob@example.com/feed"),
                OpmlFeed(name = "Anonymous", url = "http://example.com/feed")
            )
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(3, result.imported)
        assertEquals(0, result.skipped)
        assertEquals(0, result.failed)
        assertEquals(
            listOf(
                "http://alice@example.com/feed",
                "http://bob@example.com/feed",
                "http://example.com/feed"
            ),
            database.feedDao().getAllFeedsSync().sortedBy { it.id }.map { it.url }
        )
    }

    @Test
    fun importStillDedupesUrlWithUserInfoIgnoringCasePortAndTrailingSlash() = runBlocking {
        val repository = repositoryWith()
        database.feedDao()
            .insertFeed(Feed(id = 7, name = "Credentialed", url = "https://user:pw@example.com:443/feed/"))

        val result = OpmlManager.importOpml(singleFeedDocument("HTTPS://user:pw@Example.COM/feed"), repository)

        assertEquals(0, result.imported)
        assertEquals(1, result.skipped)
        assertEquals(1, database.feedDao().getAllFeedsSync().size)
    }

    @Test
    fun importDeduplicatesRepeatedUrlsInsideOneDocument() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "First", url = "https://twice.example.com/feed"),
                OpmlFeed(name = "Second", url = "https://twice.example.com/feed"),
                OpmlFeed(name = "Third", url = " https://twice.example.com/feed ")
            )
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(1, result.imported)
        assertEquals(2, result.skipped)
        assertEquals(1, database.feedDao().getAllFeedsSync().size)
    }

    @Test
    fun importReusesExistingCategoryByNameInsteadOfDuplicatingIt() = runBlocking {
        val repository = repositoryWith()
        val categoryId = database.categoryDao().insertCategory(Category(name = "Tech"))

        val result = OpmlManager.importOpml(singleFeedDocument("https://a.example.com/feed", categoryPath = listOf("Tech")), repository)

        assertEquals(1, result.imported)
        assertEquals(1, database.categoryDao().getAllCategoriesSync().size)
        val inserted = database.feedDao().getAllFeedsSync().single()
        assertEquals(categoryId, inserted.categoryId)
    }

    @Test
    fun importCreatesOneCategoryForTwoFeedsSharingANameNotYetInTheDatabase() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "First", url = "https://first.example.com/feed", categoryPath = listOf("Tech")),
                OpmlFeed(name = "Second", url = "https://second.example.com/feed", categoryPath = listOf("Tech"))
            ),
            categories = listOf(OpmlCategory(name = "Tech", path = listOf("Tech")))
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(2, result.imported)
        val categories = database.categoryDao().getAllCategoriesSync()
        assertEquals(listOf("Tech"), categories.map { it.name })
        val sharedId = categories.single().id
        assertEquals(
            listOf(sharedId, sharedId),
            database.feedDao().getAllFeedsSync().sortedBy { it.name }.map { it.categoryId }
        )
    }

    @Test
    fun importCreatesChildlessCategoryDeclaredByTheDocument() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(categories = listOf(OpmlCategory(name = "Empty", path = listOf("Empty"))))

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(0, result.imported)
        assertEquals(listOf("Empty"), database.categoryDao().getAllCategoriesSync().map { it.name })
        assertFalse("a document inside the caps must not report truncation", result.truncated)
    }

    @Test
    fun importCreatesOneRowWhenANameIsBothStandaloneCategoryAndFeedParent() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "Ars", url = "https://ars.example.com/feed", categoryPath = listOf("Tech"))
            ),
            categories = listOf(OpmlCategory(name = "Tech", path = listOf("Tech")))
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(1, result.imported)
        val category = database.categoryDao().getAllCategoriesSync().single()
        assertEquals(category.id, database.feedDao().getAllFeedsSync().single().categoryId)
    }

    @Test
    fun importReusesOneNewCategoryForTwoFeedsWhenTheDocumentDeclaresNoCategories() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "First", url = "https://first.example.com/feed", categoryPath = listOf("Tech")),
                OpmlFeed(name = "Second", url = "https://second.example.com/feed", categoryPath = listOf("Tech"))
            ),
            categories = emptyList()
        )

        OpmlManager.importOpml(parsed, repository)

        val categories = database.categoryDao().getAllCategoriesSync()
        assertEquals(listOf("Tech"), categories.map { it.name })
        assertEquals(
            categories.single().id,
            database.feedDao().getAllFeedsSync().map { it.categoryId }.toSet().single()
        )
    }

    @Test
    fun importCapsCategoriesFromOneDocumentAndReportsTruncation() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            categories = (1..OpmlManager.MAX_FEEDS + 3).map { index ->
                OpmlCategory(name = "Category $index", path = listOf("Category $index"))
            }
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertTrue("a document cut by the category cap must report truncation", result.truncated)
        assertEquals(OpmlManager.MAX_FEEDS, database.categoryDao().getAllCategoriesSync().size)
    }

    @Test
    fun summaryOfACategoryCappedImportDoesNotClaimFeedsWereDropped() {
        val summary = OpmlManager.formatImportSummary(
            OpmlImportResult(imported = 0, skipped = 0, failed = 0, truncated = true)
        )

        assertTrue("the cap must still be reported: $summary", summary.lowercase().contains("stopped after"))
        assertFalse(
            "no feed was dropped here, so the toast must not say feeds were: $summary",
            summary.lowercase().contains("feeds")
        )
    }

    @Test
    fun exportThenImportRoundTripsChildlessAndPopulatedCategories() = runBlocking {
        val repository = repositoryWith()
        val xml = writeToString(
            feeds = listOf(Feed(id = 1, name = "Ars Technica", url = "https://ars.example.com/rss", categoryId = 1)),
            categories = listOf(Category(id = 1, name = "Tech"), Category(id = 2, name = "Empty"))
        )

        val result = OpmlManager.importOpml(parseOf(xml), repository)

        assertEquals(1, result.imported)
        assertEquals(0, result.failed)
        assertFalse(result.truncated)
        val categories = database.categoryDao().getAllCategoriesSync()
        assertEquals(listOf("Empty", "Tech"), categories.map { it.name }.sorted())
        assertEquals(
            categories.single { it.name == "Tech" }.id,
            database.feedDao().getAllFeedsSync().single().categoryId
        )
    }

    @Test
    fun importOfBlankXmlUrlContainerKeepsItsChildCategorized() = runBlocking {
        val repository = repositoryWith()
        val xml = """
            <opml version="2.0"><head><title>Blank</title></head><body>
              <outline text="News" xmlUrl="">
                <outline type="rss" text="Ars" xmlUrl="https://ars.example.com/feed"/>
              </outline>
            </body></opml>
        """.trimIndent()

        val result = OpmlManager.importOpml(parseOf(xml), repository)

        assertEquals(0, result.failed)
        assertEquals(1, result.imported)
        val categories = database.categoryDao().getAllCategoriesSync()
        assertEquals(listOf("News"), categories.map { it.name })
        assertEquals(categories.single().id, database.feedDao().getAllFeedsSync().single().categoryId)
    }

    @Test
    fun importPlacesNestedFeedUnderInnermostCategory() = runBlocking {
        val repository = repositoryWith()

        OpmlManager.importOpml(
            singleFeedDocument("https://nested.example.com/feed", categoryPath = listOf("News", "Tech")),
            repository
        )

        val categories = database.categoryDao().getAllCategoriesSync()
        assertEquals(listOf("Tech"), categories.map { it.name })
        assertEquals(categories.single().id, database.feedDao().getAllFeedsSync().single().categoryId)
    }

    @Test
    fun importKeepsFeedsWithoutCategoryPathUncategorized() = runBlocking {
        val repository = repositoryWith()

        OpmlManager.importOpml(singleFeedDocument("https://plain.example.com/feed"), repository)

        assertNull(database.feedDao().getAllFeedsSync().single().categoryId)
        assertTrue(database.categoryDao().getAllCategoriesSync().isEmpty())
    }

    @Test
    fun importStoresStableNameAndDisplayNameSeparately() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(
                    name = "Ars",
                    title = "Ars Technica: Engineering",
                    url = "https://arstechnica.com/rss"
                )
            )
        )

        OpmlManager.importOpml(parsed, repository)

        val stored = database.feedDao().getAllFeedsSync().single()
        assertEquals("Ars Technica: Engineering", stored.name)
        assertEquals("Ars", stored.displayName)
    }

    @Test
    fun importDoesNotCreateCategoriesForFailedEntries() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "Good", url = "https://good.example.com/feed", categoryPath = listOf("Keep")),
                OpmlFeed(name = "Bad", url = "ftp://bad.example.com/feed", categoryPath = listOf("Drop"))
            )
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertEquals(1, result.imported)
        assertEquals(1, result.failed)
        assertEquals(listOf("Keep"), database.categoryDao().getAllCategoriesSync().map { it.name })
    }

    @Test
    fun importRollsBackTheWholeTransactionWhenAWriteFails() = runBlocking {
        val repository = repositoryWith(feedDao = FailOnSecondInsertFeedDao(database.feedDao()))
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "First", url = "https://first.example.com/feed", categoryPath = listOf("News")),
                OpmlFeed(name = "Second", url = "https://second.example.com/feed", categoryPath = listOf("Music"))
            ),
            categories = listOf(OpmlCategory(name = "Empty", path = listOf("Empty")))
        )

        assertThrows(IOException::class.java) {
            runBlocking { OpmlManager.importOpml(parsed, repository) }
        }

        assertTrue(database.feedDao().getAllFeedsSync().isEmpty())
        assertTrue(database.categoryDao().getAllCategoriesSync().isEmpty())
    }

    @Test
    fun formatImportSummaryReportsCountsAndFirstFailure() {
        val summary = OpmlManager.formatImportSummary(
            OpmlImportResult(imported = 3, skipped = 2, failed = 1, failures = listOf("Bad url: ftp://x"))
        )

        assertEquals("Imported 3, skipped 2, failed 1. Bad url: ftp://x", summary)
    }

    @Test
    fun formatImportSummaryOmitsFailureDetailWhenThereAreNoFailures() {
        val summary = OpmlManager.formatImportSummary(OpmlImportResult(imported = 1, skipped = 0, failed = 0))

        assertEquals("Imported 1, skipped 0, failed 0", summary)
    }

    @Test
    fun importReportsTruncatedImportOnResultAndInSummary() = runBlocking {
        val repository = repositoryWith()
        val parsed = OpmlImport(
            feeds = listOf(
                OpmlFeed(name = "Good", url = "https://good.example.com/feed"),
                OpmlFeed(name = "Broken", url = "ftp://bad.example.com/feed")
            ),
            truncated = true
        )

        val result = OpmlManager.importOpml(parsed, repository)

        assertTrue("a capped import must be visible on the result", result.truncated)

        val summary = OpmlManager.formatImportSummary(result)
        val lowered = summary.lowercase()
        val cap = "stopped after ${OpmlManager.MAX_FEEDS}"
        assertTrue("summary must mention the dropped feeds: $summary", lowered.contains(cap))
        assertTrue(
            "the cap note belongs between the counts and the failure detail: $summary",
            lowered.indexOf(cap) > lowered.indexOf("imported ") &&
                lowered.indexOf("invalid feed url") > lowered.indexOf(cap)
        )
    }

    @Test
    fun importWithoutTruncationReportsAPlainSummary() = runBlocking {
        val repository = repositoryWith()
        val result = OpmlManager.importOpml(
            OpmlImport(feeds = listOf(OpmlFeed(name = "Good", url = "https://good.example.com/feed"))),
            repository
        )

        assertFalse(result.truncated)

        val summary = OpmlManager.formatImportSummary(result)
        val lowered = summary.lowercase()
        assertFalse("a complete import must not mention the cap: $summary", lowered.contains("stopped after"))
        assertFalse("a complete import must not mention the cap: $summary", lowered.contains("truncat"))
        assertFalse(
            "a complete import must not mention the cap: $summary",
            lowered.contains("${OpmlManager.MAX_FEEDS}")
        )
        assertEquals("Imported 1, skipped 0, failed 0", summary)
    }

    // ------------------------------------------------------------------ export: resolver contract lives in OpmlManagerExportTest
}

/** Delegates to a real Room DAO but fails the second insert so rollback can be observed. */
private class FailOnSecondInsertFeedDao(private val delegate: FeedDao) : FeedDao by delegate {
    private var inserts = 0

    override suspend fun insertFeed(feed: Feed): Long {
        inserts += 1
        if (inserts == 2) throw IOException("simulated write failure")
        return delegate.insertFeed(feed)
    }
}
