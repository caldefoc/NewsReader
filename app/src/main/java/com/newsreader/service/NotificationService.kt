package com.newsreader.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import com.newsreader.ui.ArticleDetailActivity
import java.util.UUID
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.newsreader.R
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.ui.MainActivity

object NotificationService {
    private const val CHANNEL_ID = "newsreader_articles_v1"
    private const val SEQUENCE_PREFS = "sync_notifications"
    private const val SEQUENCE_KEY = "sequence"
    
    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.app_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_description)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    internal fun isChannelEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL_ID)
        return channel != null && channel.importance != NotificationManager.IMPORTANCE_NONE
    }
    
    fun showSyncNotification(context: Context, result: SyncResult) {
        if (result.trigger == SyncTrigger.MANUAL || result.trigger == SyncTrigger.FEED_ADDED || result.wasDeferred) return
        val seen = mutableSetOf<Long>()
        val eligible = result.syncedFeeds.filter { !it.isInitialImport && it.feedId > 0L }
            .groupBy { it.feedId }
            .mapNotNull { (_, feeds) ->
                val ids = feeds.flatMap { it.insertedArticleIds }.filter { it > 0L && seen.add(it) }
                if (ids.isEmpty()) null else feeds.first().copy(insertedArticleIds = ids)
            }
        if (eligible.isEmpty()) return
        if (!SettingsRepository(context).notificationsEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled() || !isChannelEnabled(context)) return
        
        val articleIds = eligible.flatMap { it.insertedArticleIds }
        val count = articleIds.size
        val id = nextNotificationId(context) ?: return
        val intent = if (count == 1) {
            Intent(context, ArticleDetailActivity::class.java).putExtra("article_id", articleIds.single())
        } else {
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_NOTIFICATION_FEED_IDS, eligible.map { it.feedId }.toLongArray())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        intent.data = Uri.parse("newsreader://sync/$id/${UUID.randomUUID()}")
        val pendingIntent = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_IMMUTABLE
        )
        val message = context.resources.getQuantityString(
            R.plurals.notification_new_articles,
            count,
            count
        )
        val style = NotificationCompat.InboxStyle().setSummaryText(message)
        eligible.forEach {
            style.addLine(
                context.getString(
                    R.string.notification_feed_line,
                    it.displayName,
                    it.insertedArticleIds.size
                )
            )
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_title_new_articles))
            .setContentText(message)
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
        
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setDefaults(Notification.DEFAULT_ALL)
        }
        
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = builder.build()
        try {
            notificationManager.notify(id, notification)
        } catch (_: SecurityException) {
            // Permission may be revoked after the guard; the import is already committed.
        }
    }

    @Synchronized
    private fun nextNotificationId(context: Context): Int? {
        val prefs = context.getSharedPreferences(SEQUENCE_PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getInt(SEQUENCE_KEY, 0)
        val next = if (previous == Int.MAX_VALUE || previous < 0) 1 else previous + 1
        return next.takeIf { prefs.edit().putInt(SEQUENCE_KEY, next).commit() }
    }
}
