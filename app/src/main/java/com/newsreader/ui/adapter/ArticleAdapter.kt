package com.newsreader.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.util.NetworkStatus
import java.text.SimpleDateFormat
import java.util.*

class ArticleAdapter(
    private val onItemClick: (Article) -> Unit,
    private val onFavoriteClick: (Article) -> Unit,
    private val feedMap: Map<Long, String> = emptyMap()
) : ListAdapter<Article, ArticleAdapter.ArticleViewHolder>(ArticleDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ArticleViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_article, parent, false)
        return ArticleViewHolder(view)
    }

    override fun onBindViewHolder(holder: ArticleViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ArticleViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val titleTextView: TextView = itemView.findViewById(R.id.articleTitle)
        private val descriptionTextView: TextView = itemView.findViewById(R.id.articleDescription)
        private val sourceTextView: TextView = itemView.findViewById(R.id.articleSource)
        private val dateTextView: TextView = itemView.findViewById(R.id.articleDate)
        private val favoriteButton: ImageButton = itemView.findViewById(R.id.favoriteButton)
        private val thumbnailView: ImageView = itemView.findViewById(R.id.articleThumbnail)

        fun bind(article: Article) {
            val context = itemView.context
            val source = feedMap[article.feedId] ?: context.getString(R.string.unknown_source)
            val date = formatDate(article.pubDate)

            titleTextView.text = article.title
            // Strip HTML tags from description
            val cleanDescription = stripHtml(article.description)
            descriptionTextView.text = cleanDescription.ifEmpty {
                context.getString(R.string.article_no_description)
            }
            sourceTextView.text = source
            dateTextView.text = date

            // One spoken sentence describes the whole card; the individual labels are decorative.
            itemView.contentDescription = if (article.isFavorite) {
                context.getString(
                    R.string.article_row_description_favorite,
                    article.title,
                    source,
                    date
                )
            } else {
                context.getString(R.string.article_row_description, article.title, source, date)
            }

            bindThumbnail(article.imageUrl)

            // Use star icons with better visual distinction
            if (article.isFavorite) {
                favoriteButton.setImageResource(android.R.drawable.btn_star_big_on)
                favoriteButton.setColorFilter(
                    ContextCompat.getColor(context, R.color.favorite_selected)
                )
            } else {
                favoriteButton.setImageResource(android.R.drawable.btn_star_big_off)
                favoriteButton.clearColorFilter()
            }
            favoriteButton.contentDescription = context.getString(
                if (article.isFavorite) R.string.article_unfavorite else R.string.article_favorite
            )

            favoriteButton.setOnClickListener {
                onFavoriteClick(article)
            }

            itemView.setOnClickListener {
                onItemClick(article)
            }
        }
        
        /**
         * Thumbnails go through the app-owned Glide cache. Offline, the request is marked cache-only so a
         * missing image shows the placeholder instead of starting a fetch; when an earlier view cached
         * the same URL, Glide serves it from disk and the article stays visually intact.
         */
        private fun bindThumbnail(url: String) {
            if (url.isBlank()) {
                thumbnailView.visibility = View.GONE
                thumbnailView.setImageDrawable(null)
                return
            }
            thumbnailView.visibility = View.VISIBLE
            val request = Glide.with(thumbnailView)
                .load(url)
                .placeholder(R.drawable.image_placeholder)
                .error(R.drawable.image_placeholder)
            if (!NetworkStatus.isOnline(thumbnailView.context)) {
                request.onlyRetrieveFromCache(true)
            }
            request.into(thumbnailView)
        }

        private fun stripHtml(html: String): String {
            return html
                .replace("<br>", "\n")
                .replace("<br/>", "\n")
                .replace("<br />", "\n")
                .replace("</p>", "\n")
                .replace(Regex("<.*?>"), "")
                .replace(Regex("&nbsp;"), " ")
                .replace(Regex("&quot;"), "\"")
                .replace(Regex("&amp;"), "&")
                .replace(Regex("&lt;"), "<")
                .replace(Regex("&gt;"), ">")
                .trim()
        }
        
        fun setFeedName(feedName: String) {
            sourceTextView.text = feedName
        }
        
        private fun formatDate(timestamp: Long): String {
            val context = itemView.context
            if (timestamp == 0L) return context.getString(R.string.date_undated)

            val date = Date(timestamp)
            val now = Date()
            val diff = now.time - date.time
            val hours = diff / (60 * 60 * 1000)
            val days = diff / (24 * 60 * 60 * 1000)

            return when {
                hours < 1 -> context.getString(R.string.date_just_now)
                hours < 24 -> context.resources.getQuantityString(
                    R.plurals.date_hours_ago,
                    hours.toInt(),
                    hours.toInt()
                )
                days == 1L -> context.getString(R.string.date_yesterday)
                days < 7L -> context.resources.getQuantityString(
                    R.plurals.date_days_ago,
                    days.toInt(),
                    days.toInt()
                )
                else -> {
                    val locale = Locale.getDefault()
                    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMdHm")
                    SimpleDateFormat(pattern, locale).format(date)
                }
            }
        }
    }

    class ArticleDiffCallback : DiffUtil.ItemCallback<Article>() {
        override fun areItemsTheSame(oldItem: Article, newItem: Article): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: Article, newItem: Article): Boolean {
            return oldItem == newItem
        }
    }
}
