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
import java.text.SimpleDateFormat
import java.util.*

class RssParser {
    private val dateFormats = listOf(
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US),
        SimpleDateFormat("dd MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US),
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US),
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    )
    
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
                            if (feedTitle.isEmpty()) {
                                feedTitle = parser.nextText().trim()
                            } else {
                                currentItem?.set("title", parser.nextText().trim())
                            }
                        }
                        "description" -> {
                            if (feedDescription.isEmpty()) {
                                feedDescription = parser.nextText().trim()
                            } else {
                                currentItem?.set("description", parser.nextText().trim())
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
        val pubDate = parseDate(pubDateStr) ?: System.currentTimeMillis()
        val author = item["author"] ?: ""
        val guid = item["guid"] ?: link.ifEmpty { "${title}_$pubDate" }
        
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
    
    private fun parseDate(dateString: String): Long? {
        if (dateString.isEmpty()) return null
        
        for (format in dateFormats) {
            try {
                return format.parse(dateString)?.time
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                // Try next format
            }
        }
        return null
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
