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
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.*

object OpmlManager {
    
    suspend fun importOpml(context: Context, uri: Uri, repository: NewsRepository) = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                parseOpml(inputStream, repository)
            }
        } catch (e: Exception) {
            Log.e("OpmlManager", "Error importing OPML", e)
        }
    }
    
    private suspend fun parseOpml(inputStream: InputStream, repository: NewsRepository) {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(inputStream, null)
        
        var eventType = parser.eventType
        var currentCategory: Category? = null
        
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "outline" -> {
                            val type = parser.getAttributeValue(null, "type")
                            val text = parser.getAttributeValue(null, "text") ?: parser.getAttributeValue(null, "title")
                            val xmlUrl = parser.getAttributeValue(null, "xmlUrl")
                            
                            if (type == "rss" && xmlUrl != null && text != null) {
                                val feed = Feed(name = text, url = xmlUrl, categoryId = currentCategory?.id)
                                repository.insertFeed(feed)
                            } else if (text != null && xmlUrl == null) {
                                // This might be a category
                                val category = Category(name = text)
                                val categoryId = repository.insertCategory(category)
                                currentCategory = category.copy(id = categoryId)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "outline" && currentCategory != null) {
                        // Check if this is the end of a category
                        currentCategory = null
                    }
                }
            }
            eventType = parser.next()
        }
    }
    
    suspend fun exportOpml(context: Context, feeds: List<Feed>, categories: List<Category>): String? = withContext(Dispatchers.IO) {
        try {
            // Try to save to Downloads folder (more accessible)
            val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) {
                downloadsDir.mkdirs()
            }
            
            val fileName = "newsreader_export_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.opml"
            val file = File(downloadsDir, fileName)
            
            FileOutputStream(file).use { outputStream ->
                outputStream.write(generateOpml(feeds, categories).toByteArray())
            }
            
            Log.d("OpmlManager", "OPML exported to: ${file.absolutePath}")
            file.absolutePath
        } catch (e: Exception) {
            Log.e("OpmlManager", "Error exporting OPML", e)
            null
        }
    }
    
    private fun generateOpml(feeds: List<Feed>, categories: List<Category>): String {
        val builder = StringBuilder()
        builder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        builder.append("<opml version=\"1.0\">\n")
        builder.append("  <head>\n")
        builder.append("    <title>News Reader Export</title>\n")
        builder.append("    <dateCreated>${SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(Date())}</dateCreated>\n")
        builder.append("  </head>\n")
        builder.append("  <body>\n")
        
        val feedsByCategory = feeds.groupBy { it.categoryId }
        val uncategorizedFeeds = feedsByCategory[null] ?: emptyList()
        
        categories.forEach { category ->
            builder.append("    <outline text=\"${category.name}\" title=\"${category.name}\">\n")
            feedsByCategory[category.id]?.forEach { feed ->
                builder.append("      <outline type=\"rss\" text=\"${feed.name}\" xmlUrl=\"${feed.url}\"/>\n")
            }
            builder.append("    </outline>\n")
        }
        
        uncategorizedFeeds.forEach { feed ->
            builder.append("    <outline type=\"rss\" text=\"${feed.name}\" xmlUrl=\"${feed.url}\"/>\n")
        }
        
        builder.append("  </body>\n")
        builder.append("</opml>\n")
        return builder.toString()
    }
}
