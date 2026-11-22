package com.newsreader.data.download

import com.newsreader.data.dao.DownloadDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadKind
import com.newsreader.data.model.DownloadStatus
import com.newsreader.service.reader.HtmlSanitizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/**
 * Byte ceilings for user-requested offline files.
 *
 * Both are deliberately small enough that a user cannot accidentally fill the device: one oversized
 * podcast must fail on its own instead of evicting every other download, and the total stops a long
 * reading list from growing without bound.
 */
data class DownloadQuota(
    val maxFileBytes: Long = 20L * 1024L * 1024L,
    val maxTotalBytes: Long = 200L * 1024L * 1024L,
    val maxFilesPerArticle: Int = 20
)

/** One link the user's article pointed at, normalized and classed before it becomes a row. */
data class DownloadCandidate(val url: String, val kind: DownloadKind, val mimeType: String)

/** Result of trying to start one queued file. */
sealed class DownloadAdmission {
    data class Granted(val item: DownloadItem, val byteLimit: Long) : DownloadAdmission()
    object AlreadyClaimed : DownloadAdmission()
    object QuotaExceeded : DownloadAdmission()
}

/**
 * The single owner of offline download bookkeeping: candidate discovery, file names, byte accounting
 * and the state machine. [com.newsreader.work.DownloadWorker] does the I/O; everything it decides about
 * quota or status is read from here.
 *
 * A mutex serializes admission and completion so two article downloads running at once cannot both
 * believe the same bytes are free. It is process-local, which matches the app's single-process
 * WorkManager setup; the database remains the durable record.
 */
class DownloadStore(
    private val dao: DownloadDao,
    private val storageDir: File,
    private val quota: DownloadQuota = DownloadQuota(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val admissionMutex = Mutex()

    val storageDirectory: File
        get() = storageDir

    /** The per-file ceiling, exposed so the worker can tell a per-file rejection from a total-quota one. */
    val maxFileBytes: Long
        get() = quota.maxFileBytes

    fun observeUsageBytes(): Flow<Long> = dao.observeCompletedBytes()

    suspend fun currentUsageBytes(): Long = dao.completedBytes()

    suspend fun remainingBytes(): Long =
        (quota.maxTotalBytes - dao.completedBytes()).coerceAtLeast(0L)

    /**
     * Queues every downloadable link the article carries. Existing rows (including completed ones) are
     * left alone; the unique index on (articleId, url) is what makes a second tap harmless.
     */
    suspend fun register(article: Article): List<Long> {
        val inserted = mutableListOf<Long>()
        val now = clock()
        for (candidate in candidatesFor(article)) {
            if (dao.getByUrl(article.id, candidate.url) != null) continue
            val id = dao.insert(
                DownloadItem(
                    articleId = article.id,
                    url = candidate.url,
                    kind = candidate.kind,
                    mimeType = candidate.mimeType,
                    status = DownloadStatus.PENDING,
                    createdAt = now,
                    updatedAt = now
                )
            )
            if (id > 0L) inserted += id
        }
        return inserted
    }

    /** Re-opens items that permanently failed, for a deliberate second request. */
    suspend fun requeueFailed(articleId: Long): Int = dao.requeueFailed(articleId, clock())

    suspend fun nextPending(articleId: Long): DownloadItem? = dao.nextPending(articleId)

    /** Completed files for one article, used by the reader to offer local playback. */
    suspend fun completedForArticle(articleId: Long): List<DownloadItem> =
        dao.completedForArticle(articleId)

    /**
     * Claims one pending item and returns the byte ceiling its fetch may use: the per-file limit capped
     * by what is left of the total quota. When no space is left the row is failed immediately with a
     * quota reason rather than being downloaded and then discarded.
     */
    suspend fun admit(item: DownloadItem): DownloadAdmission = admissionMutex.withLock {
        val remaining = (quota.maxTotalBytes - dao.completedBytes()).coerceAtLeast(0L)
        if (remaining <= 0L) {
            dao.markFailed(item.id, ERROR_QUOTA_EXCEEDED, clock())
            return@withLock DownloadAdmission.QuotaExceeded
        }
        val limit = minOf(quota.maxFileBytes, remaining)
        if (dao.markDownloading(item.id, clock()) == 0) {
            DownloadAdmission.AlreadyClaimed
        } else {
            DownloadAdmission.Granted(item, limit)
        }
    }

    /**
     * Records a completed file. The final size is checked under the same mutex as admission because a
     * concurrent download may have consumed the remaining budget since [admit]; a file that would push
     * the total over the limit is deleted and the row failed.
     */
    suspend fun complete(item: DownloadItem, file: File, bytes: Long): Boolean = admissionMutex.withLock {
        val overQuota = bytes > quota.maxFileBytes ||
            dao.completedBytes() + bytes > quota.maxTotalBytes
        if (overQuota) {
            deleteOwnedFile(file)
            dao.markFailed(
                item.id,
                if (bytes > quota.maxFileBytes) ERROR_FILE_TOO_LARGE else ERROR_QUOTA_EXCEEDED,
                clock()
            )
            return@withLock false
        }
        val changed = dao.markComplete(item.id, file.absolutePath, bytes, clock())
        if (changed == 0) {
            // The row was removed or otherwise moved on while the fetch was running.
            deleteOwnedFile(file)
            false
        } else {
            true
        }
    }

    suspend fun fail(id: Long, message: String) {
        dao.markFailed(id, message, clock())
    }

    suspend fun retryLater(id: Long, message: String) {
        dao.markRetry(id, message, clock())
    }

    /** Removes one article's rows and the files they pointed at. Article read/favorite state is untouched. */
    suspend fun removeForArticle(articleId: Long): Int {
        val items = dao.getByArticle(articleId)
        items.forEach { item -> item.localPath?.let { deleteOwnedFile(File(it)) } }
        dao.deleteByArticle(articleId)
        return items.size
    }

    /** Removes every stored file and row; used by the settings "Remove downloads" action. */
    suspend fun removeAll(): Int {
        val items = dao.getAll()
        items.forEach { item -> item.localPath?.let { deleteOwnedFile(File(it)) } }
        dao.deleteAll()
        return items.size
    }

    /** Deterministic, app-private destination for one ordered file. */
    fun fileFor(item: DownloadItem): File {
        ensureStorage()
        return File(storageDir, fileNameFor(item.url, item.mimeType, item.kind))
    }

    /**
     * Finds linked images and playable media without ever fetching the article body. Each candidate is
     * normalized to absolute HTTPS and de-duplicated; relative `<img>` references resolve against the
     * article link, which is the only base the reader trusts.
     */
    fun candidatesFor(article: Article): List<DownloadCandidate> {
        val result = LinkedHashMap<String, DownloadCandidate>()

        fun add(raw: String?, kind: DownloadKind, declaredType: String) {
            val url = normalizedDownloadUrl(raw) ?: return
            val mime = mediaTypeFor(declaredType, url)
            val existing = result[url]
            if (existing == null) {
                result[url] = DownloadCandidate(url, kind, mime)
            } else if (existing.kind == DownloadKind.IMAGE && kind == DownloadKind.MEDIA) {
                // The same URL being both a lead image and an enclosure is still playable media.
                result[url] = DownloadCandidate(url, DownloadKind.MEDIA, mime)
            }
        }

        add(article.imageUrl, DownloadKind.IMAGE, "")
        val enclosureKind = enclosureKind(article.enclosureType, article.enclosureUrl)
        if (enclosureKind != null) add(article.enclosureUrl, enclosureKind, article.enclosureType)

        val base = article.link.takeIf { it.isNotBlank() }
        if (base != null) {
            for (html in listOf(article.content, article.description)) {
                if (html.isBlank()) continue
                Jsoup.parseBodyFragment(html, base).select("img[src]").forEach { image ->
                    add(image.attr("abs:src"), DownloadKind.IMAGE, "")
                }
            }
        }

        return result.values.take(quota.maxFilesPerArticle)
    }

    private fun normalizedDownloadUrl(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val validated = HtmlSanitizer.validatedArticleUrl(value) ?: return null
        // Downloads are transport-hardened like feeds: no cleartext, no credentials in the URL.
        return validated.takeIf { it.startsWith("https://", ignoreCase = true) }
    }

    private fun enclosureKind(type: String, url: String): DownloadKind? {
        if (url.isBlank()) return null
        val mime = type.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when {
            mime.startsWith("image/") -> DownloadKind.IMAGE
            mime.startsWith("audio/") || mime.startsWith("video/") -> DownloadKind.MEDIA
            mime in APPLICATION_MEDIA_TYPES -> DownloadKind.MEDIA
            // A declared non-media type (text/html, application/pdf, ...) is not something to store.
            mime.isNotEmpty() -> null
            else -> when (extensionOf(url)) {
                in IMAGE_EXTENSIONS -> DownloadKind.IMAGE
                in MEDIA_EXTENSIONS -> DownloadKind.MEDIA
                else -> null
            }
        }
    }

    private fun mediaTypeFor(declaredType: String, url: String): String {
        val declared = declaredType.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (declared.isNotEmpty()) return declared
        return when (extensionOf(url)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "bmp" -> "image/bmp"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            else -> ""
        }
    }

    private fun extensionOf(url: String): String {
        val path = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
        val dot = path.lastIndexOf('.')
        if (dot < 0 || dot == path.lastIndex) return ""
        return path.substring(dot + 1).lowercase(Locale.ROOT).take(8)
    }

    private fun fileNameFor(url: String, mimeType: String, kind: DownloadKind): String {
        val extension = extensionFor(mimeType, url, kind)
        return sha256(url) + "." + extension
    }

    private fun extensionFor(mimeType: String, url: String, kind: DownloadKind): String {
        val fromUrl = extensionOf(url)
        if (fromUrl.isNotEmpty()) return fromUrl
        return when (mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/avif" -> "avif"
            "image/bmp" -> "bmp"
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/aac" -> "m4a"
            "audio/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            else -> if (kind == DownloadKind.IMAGE) "img" else "media"
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private fun ensureStorage() {
        if (!storageDir.exists()) storageDir.mkdirs()
    }

    /** Deletes only files that really live under this store's directory. */
    private fun deleteOwnedFile(file: File) {
        try {
            val root = storageDir.canonicalFile
            val target = file.canonicalFile
            if (!target.path.startsWith(root.path + File.separator)) return
            if (target.exists()) target.delete()
        } catch (_: IOException) {
            // A file that cannot be canonicalized is not one this store should remove.
        }
    }

    companion object {
        const val ERROR_QUOTA_EXCEEDED = "Not enough offline storage space"
        const val ERROR_FILE_TOO_LARGE = "File is larger than the per-file download limit"

        private val APPLICATION_MEDIA_TYPES = setOf(
            "application/ogg", "application/mp4", "application/x-ogg"
        )
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
        private val MEDIA_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "mp4", "m4v", "webm", "mov"
        )
    }
}
