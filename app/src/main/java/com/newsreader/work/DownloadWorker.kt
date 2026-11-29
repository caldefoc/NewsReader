package com.newsreader.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.download.DownloadAdmission
import com.newsreader.data.download.DownloadStore
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedUrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Fetches the files one article pointed at, after the user explicitly asked to keep that article.
 *
 * Nothing enqueues this worker from a feed sync. The only entry point is [DownloadScheduler], called
 * from the article screen, so background updates can keep parsing feeds without ever spending the
 * user's data on body media.
 *
 * Every transition goes through [DownloadStore], which owns the quota. The worker only performs bounded
 * I/O: a response is streamed into a temporary file and abandoned as soon as it crosses the admitted
 * byte limit, so a hostile or mistaken server cannot fill the device between two quota checks.
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val articleId = inputData.getLong(EXTRA_ARTICLE_ID, NO_ARTICLE_ID)
        if (articleId <= 0L) return@withContext Result.failure()

        val app = applicationContext as NewsReaderApplication
        val store = app.downloadStore
        val article = app.repository.getArticleById(articleId)
        if (article == null) {
            // The article was deleted before the request ran; dropping its rows is the whole job.
            store.removeForArticle(articleId)
            return@withContext Result.success()
        }
        val feed = app.repository.getFeedById(article.feedId)
        // Global Wi-Fi-only and the per-feed switch both mean "no metered network". Re-read here because
        // the constraint was chosen when the request was enqueued and the user may have changed it since.
        val wifiOnly = SettingsRepository(applicationContext).wifiOnly || feed?.wifiOnly == true

        when (DownloadNetworkPolicy.evaluate(applicationContext, wifiOnly)) {
            DownloadNetworkPolicy.Decision.NO_NETWORK,
            DownloadNetworkPolicy.Decision.NEEDS_WIFI,
            DownloadNetworkPolicy.Decision.ROAMING -> return@withContext Result.retry()
            DownloadNetworkPolicy.Decision.ALLOWED -> Unit
        }

        // Reclaim before looking for work. A row still marked DOWNLOADING here was left by a process that
        // died mid-file: nextPending would skip it, the loop would find nothing, and this run would report
        // success while the article stayed unsaveable.
        store.reclaimInterrupted(articleId)

        var shouldRetry = false
        while (true) {
            val item = store.nextPending(articleId) ?: break
            when (val admission = store.admit(item)) {
                DownloadAdmission.QuotaExceeded, DownloadAdmission.AlreadyClaimed -> Unit
                is DownloadAdmission.Granted -> {
                    val outcome = fetch(store, admission.item, admission.byteLimit)
                    currentCoroutineContext().ensureActive()
                    when (outcome) {
                        is FetchOutcome.Success -> store.complete(admission.item, outcome.file, outcome.bytes)
                        is FetchOutcome.TooLarge -> store.fail(
                            item.id,
                            if (admission.byteLimit >= store.maxFileBytes) {
                                DownloadStore.ERROR_FILE_TOO_LARGE
                            } else {
                                DownloadStore.ERROR_QUOTA_EXCEEDED
                            }
                        )
                        is FetchOutcome.Permanent -> store.fail(item.id, outcome.message)
                        is FetchOutcome.Retryable -> {
                            if (runAttemptCount + 1 < MAX_ATTEMPTS) {
                                store.retryLater(item.id, outcome.message)
                                shouldRetry = true
                            } else {
                                // Out of attempts: leave a truthful terminal state instead of a row that
                                // looks queued forever.
                                store.fail(item.id, outcome.message)
                            }
                            break
                        }
                    }
                }
            }
        }

        if (shouldRetry) Result.retry() else Result.success()
    }

    private suspend fun fetch(store: DownloadStore, item: DownloadItem, maxBytes: Long): FetchOutcome {
        var current: HttpUrl = try {
            FeedUrlPolicy.parse(item.url).also { FeedUrlPolicy.checkFetchAllowed(it, false) }
        } catch (_: FeedFetchException) {
            return FetchOutcome.Permanent("This download address is not allowed")
        }

        var redirects = 0
        while (true) {
            val call = CLIENT.newCall(
                Request.Builder()
                    .url(current)
                    .header("Accept", ACCEPT_HEADER)
                    // No transparent gzip: the byte limit must count what reaches the disk.
                    .header("Accept-Encoding", "identity")
                    .build()
            )
            val cancellation = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            try {
                val response = try {
                    call.execute()
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    return FetchOutcome.Retryable("Could not reach the download server")
                }

                val code = response.code
                if (code in REDIRECT_CODES) {
                    val location = response.header("Location")
                    response.close()
                    val next = try {
                        FeedUrlPolicy.redirect(current, location).also {
                            FeedUrlPolicy.checkFetchAllowed(it, false, current)
                        }
                    } catch (_: FeedFetchException) {
                        return FetchOutcome.Permanent("The download server redirected to an unsafe address")
                    }
                    if (++redirects > MAX_REDIRECTS) {
                        return FetchOutcome.Permanent("Too many redirects")
                    }
                    current = next
                    continue
                }

                response.use {
                    if (code != HTTP_OK) return statusOutcome(code)
                    val body = it.body ?: return FetchOutcome.Retryable("The download server sent no data")
                    if (!acceptableContentType(it.header("Content-Type"))) {
                        return FetchOutcome.Permanent("The server returned an unsupported file type")
                    }
                    val declared = body.contentLength()
                    if (declared > maxBytes) return FetchOutcome.TooLarge

                    val target = store.fileFor(item)
                    // Row-derived scratch name: an interrupted attempt leaves a file its own next attempt
                    // overwrites, so repeats cannot accumulate partials the way a random temp name would.
                    val temp = store.scratchFileFor(item)
                    try {
                        val bytes = copyBounded(body.byteStream(), temp, maxBytes)
                        if (bytes <= 0L) return FetchOutcome.Permanent("The downloaded file was empty")
                        if (target.exists()) target.delete()
                        if (!temp.renameTo(target)) {
                            temp.copyTo(target, overwrite = true)
                            temp.delete()
                        }
                        return FetchOutcome.Success(target, bytes)
                    } catch (_: TooLargeDownload) {
                        return FetchOutcome.TooLarge
                    } catch (_: IOException) {
                        currentCoroutineContext().ensureActive()
                        return FetchOutcome.Retryable("The download was interrupted")
                    } finally {
                        if (temp.exists()) temp.delete()
                    }
                }
            } finally {
                cancellation.dispose()
            }
        }
    }

    private suspend fun copyBounded(input: InputStream, target: File, maxBytes: Long): Long {
        var total = 0L
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                currentCoroutineContext().ensureActive()
                if (read == -1) break
                total += read
                if (total > maxBytes) throw TooLargeDownload()
                output.write(buffer, 0, read)
            }
        }
        return total
    }

    private fun statusOutcome(code: Int): FetchOutcome = when (code) {
        408, 425, 429 -> FetchOutcome.Retryable("The download server is busy")
        in 500..599 -> FetchOutcome.Retryable("The download server returned HTTP $code")
        else -> FetchOutcome.Permanent("The download server returned HTTP $code")
    }

    private fun acceptableContentType(value: String?): Boolean {
        val type = value?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return true
        if (type.isEmpty()) return true
        return type.startsWith("image/") || type.startsWith("audio/") || type.startsWith("video/") ||
            type in APPLICATION_FILE_TYPES
    }

    private sealed class FetchOutcome {
        data class Success(val file: File, val bytes: Long) : FetchOutcome()
        object TooLarge : FetchOutcome()
        data class Permanent(val message: String) : FetchOutcome()
        data class Retryable(val message: String) : FetchOutcome()
    }

    private class TooLargeDownload : IOException()

    companion object {
        const val EXTRA_ARTICLE_ID = "download_article_id"
        const val UNIQUE_NAME_PREFIX = "article-download-"
        const val DOWNLOAD_WORK_TAG = "article-download"
        internal const val MAX_ATTEMPTS = 3

        private const val NO_ARTICLE_ID = -1L
        private const val HTTP_OK = 200
        private const val MAX_REDIRECTS = 3
        private const val BUFFER_BYTES = 16 * 1024
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val APPLICATION_FILE_TYPES = setOf(
            "application/octet-stream", "binary/octet-stream", "application/ogg",
            "application/mp4", "application/x-ogg"
        )
        private const val ACCEPT_HEADER =
            "image/*, audio/*, video/*, application/octet-stream, application/ogg;q=0.8"

        private val CLIENT = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        /**
         * One request per article. The constraint mirrors the user's policy so the system does not even
         * wake the app on a metered network when Wi-Fi-only is on; the runtime check in [doWork] is the
         * second half, because "unmetered" is not the same thing as "Wi-Fi".
         */
        fun request(articleId: Long, wifiOnly: Boolean): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(EXTRA_ARTICLE_ID to articleId))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(
                            if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                        )
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(DOWNLOAD_WORK_TAG)
                .build()

        fun uniqueName(articleId: Long): String = UNIQUE_NAME_PREFIX + articleId
    }
}

/**
 * Network gate for request-driven downloads.
 *
 * `UNMETERED` from WorkManager also admits unmetered cellular, while the Settings label is "Wi-Fi
 * Only", so transport is checked explicitly. Roaming is refused unconditionally: a user request is not
 * consent to pay roaming charges, and deferring costs nothing because WorkManager will run it again.
 */
internal object DownloadNetworkPolicy {
    enum class Decision { ALLOWED, NO_NETWORK, NEEDS_WIFI, ROAMING }

    fun evaluate(context: Context, wifiOnly: Boolean): Decision {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return Decision.NO_NETWORK
        // activeNetwork/getNetworkCapabilities are API 23+. The rest of the app targets API 21, so fall
        // back to the legacy info object there instead of crashing on an old device.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val info = manager.activeNetworkInfo ?: return Decision.NO_NETWORK
            @Suppress("DEPRECATION")
            if (!info.isConnected) return Decision.NO_NETWORK
            @Suppress("DEPRECATION")
            if (wifiOnly && info.type != ConnectivityManager.TYPE_WIFI) return Decision.NEEDS_WIFI
            return Decision.ALLOWED
        }
        val network = manager.activeNetwork ?: return Decision.NO_NETWORK
        val capabilities = manager.getNetworkCapabilities(network) ?: return Decision.NO_NETWORK
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return Decision.NO_NETWORK
        }
        // NET_CAPABILITY_NOT_ROAMING only exists from API 28. Below that there is no capability to read;
        // refusing every download would be worse than allowing a Wi-Fi request on an old device.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        ) {
            return Decision.ROAMING
        }
        if (wifiOnly && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return Decision.NEEDS_WIFI
        }
        return Decision.ALLOWED
    }
}
