package com.newsreader.service

import android.util.Log
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.io.InputStream
import java.net.URL

class RssParser {
    suspend fun parseFeed(url: String, feedId: Long = 0): Pair<Feed?, List<Article>> = withContext(Dispatchers.IO) {
        try {
            val connection = URL(url).openConnection()
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.getInputStream().use { inputStream ->
                parseRssFeed(inputStream, url, feedId)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            Log.e("RssParser", "Network error parsing feed: $url", error)
            throw error
        } catch (error: Exception) {
            Log.e("RssParser", "Error parsing feed: $url", error)
            Pair(null, emptyList())
        }
    }
    
    private fun parseRssFeed(inputStream: InputStream, url: String, feedId: Long): Pair<Feed?, List<Article>> {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(inputStream, "UTF-8")
        
        var feedTitle = ""
        var feedDescription = ""
        val articles = mutableListOf<Article>()
        
        var eventType = parser.eventType
        var currentItem: MutableMap<String, String>? = null
        
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "title" -> {
                            // Ownership is decided by nesting, never by whether the channel value is
                            // still empty: a feed without a channel <title> would otherwise swallow the
                            // first item's title.
                            val text = parser.nextText().trim()
                            val item = currentItem
                            if (item != null) {
                                item["title"] = text
                            } else if (feedTitle.isEmpty()) {
                                feedTitle = text
                            }
                        }
                        "description" -> {
                            val text = parser.nextText().trim()
                            val item = currentItem
                            if (item != null) {
                                item["description"] = text
                            } else if (feedDescription.isEmpty()) {
                                feedDescription = text
                            }
                        }
                        "link" -> {
                            currentItem?.set("link", parser.nextText().trim())
                        }
                        "pubdate", "published" -> {
                            currentItem?.set("pubDate", parser.nextText().trim())
                        }
                        "author" -> {
                            currentItem?.set("author", parser.nextText().trim())
                        }
                        "guid" -> {
                            currentItem?.set("guid", parser.nextText().trim())
                        }
                        "item", "entry" -> {
                            currentItem = mutableMapOf()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true) || parser.name.equals("entry", ignoreCase = true)) {
                        currentItem?.let { item ->
                            val article = convertMapToArticle(item, feedId)
                            article?.let { articles.add(it) }
                        }
                        currentItem = null
                    }
                }
            }
            eventType = parser.next()
        }
        
        val feed = if (feedTitle.isNotEmpty()) {
            Feed(name = feedTitle, url = url, description = feedDescription)
        } else {
            null
        }
        
        return Pair(feed, articles)
    }
    
    private fun convertMapToArticle(item: Map<String, String>, feedId: Long): Article? {
        val title = item["title"] ?: return null
        val link = item["link"] ?: ""
        val description = item["description"] ?: ""
        val pubDateStr = item["pubDate"] ?: ""
        val pubDate = FeedDateParser.parseToEpochMillis(pubDateStr) ?: 0L
        val author = item["author"] ?: ""
        // A blank <guid></guid> counts as absent: sync updates rows by (guid, feedId), so an empty
        // guid would collapse every blank-guid item of a feed onto a single row.
        val guid = item["guid"]?.takeIf { it.isNotBlank() } ?: link.ifEmpty { "${title}_$pubDate" }
        
        return Article(
            feedId = feedId,
            title = title,
            link = link,
            description = description,
            content = description,
            pubDate = pubDate,
            author = author,
            guid = guid
        )
    }
    
    suspend fun fetchFullContent(url: String): String = withContext(Dispatchers.IO) {
        try {
            val connection = URL(url).openConnection()
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.getInputStream().bufferedReader().use { it.readText() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("RssParser", "Error fetching full content: $url", error)
            ""
        }
    }
}
