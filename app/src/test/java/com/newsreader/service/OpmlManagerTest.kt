package com.newsreader.service

import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Method

class OpmlManagerTest {

    private lateinit var generateOpmlMethod: Method

    @Before
    fun setup() {
        // For Kotlin `object`, methods are instance methods on the singleton
        generateOpmlMethod = OpmlManager::class.java.getDeclaredMethod(
            "generateOpml", List::class.java, List::class.java
        )
        generateOpmlMethod.isAccessible = true
    }

    private fun invokeGenerateOpml(feeds: List<Feed>, categories: List<Category>): String {
        return generateOpmlMethod.invoke(OpmlManager, feeds, categories) as String
    }

    // --- generateOpml: Happy path ---

    @Test
    fun generateOpmlWithFeedsAndCategories() {
        val categories = listOf(Category(id = 1, name = "Tech"))
        val feeds = listOf(
            Feed(id = 1, name = "Ars Technica", url = "http://arstechnica.com/rss", categoryId = 1L),
            Feed(id = 2, name = "TechCrunch", url = "http://techcrunch.com/rss", categoryId = 1L)
        )

        val result = invokeGenerateOpml(feeds, categories)

        assertTrue(result.contains("<?xml version=\"1.0\""))
        assertTrue(result.contains("<opml version=\"1.0\">"))
        assertTrue(result.contains("<outline text=\"Tech\" title=\"Tech\">"))
        assertTrue(result.contains("xmlUrl=\"http://arstechnica.com/rss\""))
        assertTrue(result.contains("xmlUrl=\"http://techcrunch.com/rss\""))
        assertTrue(result.contains("</opml>"))
    }

    @Test
    fun generateOpmlWithUncategorizedFeeds() {
        val feeds = listOf(
            Feed(id = 1, name = "Blog", url = "http://blog.com/rss")
        )

        val result = invokeGenerateOpml(feeds, emptyList())

        assertTrue(result.contains("xmlUrl=\"http://blog.com/rss\""))
    }

    @Test
    fun generateOpmlWithMixedFeeds() {
        val categories = listOf(Category(id = 1, name = "Music"))
        val feeds = listOf(
            Feed(id = 1, name = "MusicFeed", url = "http://music.com", categoryId = 1L),
            Feed(id = 2, name = "UnCat", url = "http://uncat.com")
        )

        val result = invokeGenerateOpml(feeds, categories)

        assertTrue(result.contains("<outline text=\"Music\""))
        assertTrue(result.contains("xmlUrl=\"http://music.com\""))
        assertTrue(result.contains("xmlUrl=\"http://uncat.com\""))
    }

    @Test
    fun generateOpmlIncludesDateCreated() {
        val result = invokeGenerateOpml(emptyList(), emptyList())
        assertTrue(result.contains("<dateCreated>"))
    }

    // --- generateOpml: Edge cases ---

    @Test
    fun generateOpmlWithEmptyFeedsAndCategories() {
        val result = invokeGenerateOpml(emptyList(), emptyList())

        assertTrue(result.contains("<opml version=\"1.0\">"))
        assertTrue(result.contains("<body>"))
        assertTrue(result.contains("</body>"))
    }

    @Test
    fun generateOpmlWithEmptyCategory() {
        val categories = listOf(Category(id = 1, name = "Empty"))
        val feeds = emptyList<Feed>()

        val result = invokeGenerateOpml(feeds, categories)

        assertTrue(result.contains("<outline text=\"Empty\""))
        assertFalse(result.contains("xmlUrl="))
    }

    @Test
    fun generateOpmlWithSpecialCharactersInName() {
        val feeds = listOf(Feed(id = 1, name = "Tom & Jerry's Feed", url = "http://test.com"))

        val result = invokeGenerateOpml(feeds, emptyList())
        assertTrue(result.contains("Tom & Jerry"))
    }

    @Test
    fun generateOpmlHasValidStructure() {
        val result = invokeGenerateOpml(emptyList(), emptyList())

        assertTrue(result.startsWith("<?xml"))
        assertTrue(result.contains("<opml"))
        assertTrue(result.contains("<head>"))
        assertTrue(result.contains("</head>"))
        assertTrue(result.contains("<body>"))
        assertTrue(result.contains("</body>"))
        assertTrue(result.contains("</opml>"))
    }

    @Test
    fun generateOpmlFeedTextAttributeUsesFeedName() {
        val feeds = listOf(Feed(id = 1, name = "My Feed", url = "http://myfeed.com/rss"))

        val result = invokeGenerateOpml(feeds, emptyList())
        assertTrue(result.contains("text=\"My Feed\""))
    }
}
