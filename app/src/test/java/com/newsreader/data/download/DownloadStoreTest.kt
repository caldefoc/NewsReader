package com.newsreader.data.download

import com.newsreader.data.dao.DownloadDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadKind
import com.newsreader.data.model.DownloadStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The download state machine and quota rules, exercised without Room or the network.
 *
 * The fake DAO below reproduces the status guards from [DownloadDao] (markDownloading only from PENDING,
 * markComplete only from DOWNLOADING), so these tests fail if a transition starts accepting an illegal
 * predecessor rather than only if the happy path changes.
 */
class DownloadStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun newStore(
        dao: FakeDownloadDao = FakeDownloadDao(),
        quota: DownloadQuota = DownloadQuota()
    ): Pair<DownloadStore, FakeDownloadDao> {
        val store = DownloadStore(
            dao = dao,
            storageDir = File(temporaryFolder.root, "downloads"),
            quota = quota,
            clock = { 1_000L }
        )
        return store to dao
    }

    @Test
    fun registerStoresLinkedImagesAndMediaAsPendingAndDeduplicates() = runBlocking {
        val (store, dao) = newStore()
        val article = article(
            id = 42,
            link = "https://example.com/posts/one",
            imageUrl = "https://cdn.example.com/lead.jpg",
            enclosureUrl = "https://cdn.example.com/episode.mp3",
            enclosureType = "audio/mpeg",
            content = """<p><img src="https://cdn.example.com/body.png"></p>""",
            description = """<img src="/inline.gif">"""
        )

        val ids = store.register(article)

        assertEquals(4, ids.size)
        val rows = dao.getByArticle(42)
        assertEquals(
            setOf(
                "https://cdn.example.com/lead.jpg",
                "https://cdn.example.com/episode.mp3",
                "https://cdn.example.com/body.png",
                "https://example.com/inline.gif"
            ),
            rows.map { it.url }.toSet()
        )
        assertEquals(
            DownloadKind.MEDIA,
            rows.first { it.url.endsWith("episode.mp3") }.kind
        )
        assertEquals(
            DownloadKind.IMAGE,
            rows.first { it.url.endsWith("lead.jpg") }.kind
        )
        assertTrue("every fresh request starts queued", rows.all { it.status == DownloadStatus.PENDING })
        assertEquals("a second tap must not duplicate rows", emptyList<Long>(), store.register(article))
    }

    @Test
    fun pendingToDownloadingToCompleteIsTheOnlySuccessfulPath() = runBlocking {
        val (store, dao) = newStore()
        store.register(article(id = 7, imageUrl = "https://cdn.example.com/lead.jpg"))
        val pending = store.nextPending(7)!!

        val admission = store.admit(pending)
        assertTrue(admission is DownloadAdmission.Granted)
        admission as DownloadAdmission.Granted
        assertEquals(DownloadStatus.DOWNLOADING, dao.item(pending.id)!!.status)
        assertEquals("the per-file limit is the ceiling", 20L * 1024L * 1024L, admission.byteLimit)

        val file = store.fileFor(pending)
        file.writeBytes(ByteArray(10))
        assertTrue(store.complete(pending, file, 10))

        val finished = dao.item(pending.id)!!
        assertEquals(DownloadStatus.COMPLETE, finished.status)
        assertEquals(10L, finished.bytes)
        assertEquals(file.absolutePath, finished.localPath)
        assertEquals(10L, store.currentUsageBytes())
        assertNull("completed rows are never handed out again", store.nextPending(7))
    }

    @Test
    fun failureRecordsTheReasonAndDoesNotCountBytes() = runBlocking {
        val (store, dao) = newStore()
        store.register(article(id = 8, imageUrl = "https://cdn.example.com/lead.jpg"))
        val item = store.nextPending(8)!!
        assertTrue(store.admit(item) is DownloadAdmission.Granted)

        store.fail(item.id, "The download server returned HTTP 404")

        val failed = dao.item(item.id)!!
        assertEquals(DownloadStatus.FAILED, failed.status)
        assertEquals("The download server returned HTTP 404", failed.error)
        assertEquals(0L, failed.bytes)
        assertEquals(0L, store.currentUsageBytes())
    }

    @Test
    fun retryableFailureReturnsToPendingSoTheWorkerCanFindItAgain() = runBlocking {
        val (store, dao) = newStore()
        store.register(article(id = 9, imageUrl = "https://cdn.example.com/lead.jpg"))
        val item = store.nextPending(9)!!
        assertTrue(store.admit(item) is DownloadAdmission.Granted)

        store.retryLater(item.id, "The download was interrupted")

        val queued = dao.item(item.id)!!
        assertEquals(DownloadStatus.PENDING, queued.status)
        assertEquals("The download was interrupted", queued.error)
        assertEquals(item.id, store.nextPending(9)!!.id)
    }

    @Test
    fun admittingWhenTheTotalQuotaIsFullFailsWithoutFetching() = runBlocking {
        val quota = DownloadQuota(maxFileBytes = 1_000L, maxTotalBytes = 1_000L)
        val (store, dao) = newStore(quota = quota)
        store.register(article(id = 10, imageUrl = "https://cdn.example.com/used.jpg"))
        val used = store.nextPending(10)!!
        assertTrue(store.admit(used) is DownloadAdmission.Granted)
        val usedFile = store.fileFor(used)
        usedFile.writeBytes(ByteArray(1_000))
        assertTrue(store.complete(used, usedFile, 1_000))

        store.register(article(id = 11, imageUrl = "https://cdn.example.com/rejected.jpg"))
        val rejected = store.nextPending(11)!!
        val admission = store.admit(rejected)

        assertTrue(admission is DownloadAdmission.QuotaExceeded)
        val failed = dao.item(rejected.id)!!
        assertEquals(DownloadStatus.FAILED, failed.status)
        assertEquals(DownloadStore.ERROR_QUOTA_EXCEEDED, failed.error)
        assertEquals(1_000L, store.currentUsageBytes())
    }

    @Test
    fun admissionLimitIsTheRemainingTotalWhenItIsSmallerThanTheFileCap() = runBlocking {
        val quota = DownloadQuota(maxFileBytes = 1_000L, maxTotalBytes = 1_000L)
        val (store, _) = newStore(quota = quota)
        store.register(article(id = 12, imageUrl = "https://cdn.example.com/used.jpg"))
        val used = store.nextPending(12)!!
        val usedAdmission = store.admit(used) as DownloadAdmission.Granted
        assertEquals(1_000L, usedAdmission.byteLimit)
        val usedFile = store.fileFor(used)
        usedFile.writeBytes(ByteArray(750))
        assertTrue(store.complete(used, usedFile, 750))

        store.register(article(id = 13, imageUrl = "https://cdn.example.com/small.jpg"))
        val next = store.nextPending(13)!!
        val admission = store.admit(next) as DownloadAdmission.Granted
        assertEquals("only the 250 bytes left may be spent", 250L, admission.byteLimit)
    }

    @Test
    fun completingAboveTheCapDeletesTheFileAndFailsTheRow() = runBlocking {
        val quota = DownloadQuota(maxFileBytes = 100L, maxTotalBytes = 1_000L)
        val (store, dao) = newStore(quota = quota)
        store.register(article(id = 14, imageUrl = "https://cdn.example.com/huge.jpg"))
        val item = store.nextPending(14)!!
        assertTrue(store.admit(item) is DownloadAdmission.Granted)
        val file = store.fileFor(item)
        file.writeBytes(ByteArray(101))

        assertFalse(store.complete(item, file, 101))

        assertFalse("the oversized file must not remain on disk", file.exists())
        val failed = dao.item(item.id)!!
        assertEquals(DownloadStatus.FAILED, failed.status)
        assertEquals(DownloadStore.ERROR_FILE_TOO_LARGE, failed.error)
        assertEquals(0L, store.currentUsageBytes())
    }

    @Test
    fun removingAnArticleDeletesRowsAndOwnedFilesOnly() = runBlocking {
        val (store, dao) = newStore()
        store.register(article(id = 15, imageUrl = "https://cdn.example.com/lead.jpg"))
        val item = store.nextPending(15)!!
        assertTrue(store.admit(item) is DownloadAdmission.Granted)
        val file = store.fileFor(item)
        file.writeBytes(ByteArray(32))
        assertTrue(store.complete(item, file, 32))
        assertTrue(file.exists())

        val removed = store.removeForArticle(15)

        assertEquals(1, removed)
        assertTrue(dao.getByArticle(15).isEmpty())
        assertFalse(file.exists())
        assertEquals(0L, store.currentUsageBytes())
    }

    @Test
    fun reclaimInterruptedReopensOnlyTheStalledFetch() = runBlocking {
        val (store, dao) = newStore()
        store.register(article(id = 18, imageUrl = "https://cdn.example.com/a.jpg"))
        store.register(article(id = 18, imageUrl = "https://cdn.example.com/b.jpg"))
        val stalled = store.nextPending(18)!!
        store.admit(stalled)
        val finished = store.nextPending(18)!!
        store.admit(finished)
        val doneFile = store.fileFor(finished)
        doneFile.writeBytes(ByteArray(8))
        store.complete(finished, doneFile, 8)

        val reclaimed = store.reclaimInterrupted(18)

        assertEquals("the row abandoned mid-file is handed back out", 1, reclaimed)
        assertEquals(stalled.id, store.nextPending(18)!!.id)
        assertEquals(DownloadStatus.PENDING, dao.item(stalled.id)!!.status)
        assertEquals("a finished file is not re-queued", DownloadStatus.COMPLETE, dao.item(finished.id)!!.status)
        assertEquals(8L, store.currentUsageBytes())
    }

    @Test
    fun anInterruptedAttemptReusesItsOwnScratchFileAndRemovalSweepsTheRest() = runBlocking {
        val (store, _) = newStore()
        store.register(article(id = 21, enclosureUrl = "https://cdn.example.com/big.mp3", enclosureType = "audio/mpeg"))
        val interrupted = store.nextPending(21)!!
        store.admit(interrupted)
        val scratch = store.scratchFileFor(interrupted)
        scratch.writeBytes(ByteArray(4_096))
        store.reclaimInterrupted(21)

        val retried = store.nextPending(21)!!
        assertEquals("the retry claims the leftover rather than starting a second file",
            scratch.path, store.scratchFileFor(retried).path)
        scratch.writeBytes(ByteArray(64))
        assertEquals(64L, scratch.length())
        assertEquals(1, store.storageDirectory.listFiles()?.count { it.name.endsWith(".part") })

        store.removeForArticle(21)
        assertFalse("removing the article takes its partial file with it", scratch.exists())

        File(store.storageDirectory, "download-999.part").writeBytes(ByteArray(16))
        store.removeAll()
        assertTrue("a partial with no row left is swept by the bulk removal",
            store.storageDirectory.listFiles()?.none { it.name.endsWith(".part") } == true)
    }

    @Test
    fun playableMediaFollowsTheStoredFileAndIgnoresImages() = runBlocking {
        val (store, _) = newStore()
        store.register(article(id = 19, imageUrl = "https://cdn.example.com/lead.jpg"))
        assertNull("an image alone is not playable media", store.observePlayableMedia(19).first())

        store.register(article(id = 20, enclosureUrl = "https://cdn.example.com/e.mp3", enclosureType = "audio/mpeg"))
        val media = store.nextPending(20)!!
        store.admit(media)
        assertNull("an unfinished download offers nothing", store.observePlayableMedia(20).first())
        val file = store.fileFor(media)
        file.writeBytes(ByteArray(16))
        store.complete(media, file, 16)

        assertEquals(media.id, store.observePlayableMedia(20).first()!!.id)
        file.delete()
        assertNull("a file that is no longer on disk must not be offered", store.observePlayableMedia(20).first())
    }

    @Test
    fun candidatesAreCappedPerArticleAndCleartextOrNonMediaEnclosuresAreIgnored() = runBlocking {
        val quota = DownloadQuota(maxFilesPerArticle = 2)
        val (store, _) = newStore(quota = quota)
        val manyImages = (1..5).joinToString("") { "<img src=\"https://cdn.example.com/$it.png\">" }
        val article = article(
            id = 16,
            link = "https://example.com/posts/many",
            imageUrl = "http://insecure.example.com/lead.jpg",
            enclosureUrl = "https://cdn.example.com/page.html",
            enclosureType = "text/html",
            content = manyImages
        )

        val candidates = store.candidatesFor(article)

        assertEquals(2, candidates.size)
        assertTrue("cleartext links are never queued", candidates.none { it.url.startsWith("http://") })
        assertTrue(candidates.all { it.kind == DownloadKind.IMAGE })
    }

    @Test
    fun candidatesRejectCredentialBearingAndUnsupportedUrls() = runBlocking {
        val (store, _) = newStore()
        val article = article(
            id = 17,
            imageUrl = "https://user:pass@cdn.example.com/lead.jpg",
            enclosureUrl = "data:audio/mpeg;base64,AAAA",
            enclosureType = "",
            content = """<img src="javascript:alert(1)">"""
        )

        assertTrue(store.candidatesFor(article).isEmpty())
    }

    private fun article(
        id: Long,
        link: String = "https://example.com/posts/one",
        imageUrl: String = "",
        enclosureUrl: String = "",
        enclosureType: String = "",
        content: String = "",
        description: String = ""
    ): Article = Article(
        id = id,
        feedId = 1L,
        title = "An article",
        link = link,
        imageUrl = imageUrl,
        enclosureUrl = enclosureUrl,
        enclosureType = enclosureType,
        content = content,
        description = description
    )

    private class FakeDownloadDao : DownloadDao {
        private val rows = mutableListOf<DownloadItem>()
        private var nextId = 1L

        fun item(id: Long): DownloadItem? = rows.firstOrNull { it.id == id }

        override suspend fun getByArticle(articleId: Long): List<DownloadItem> =
            rows.filter { it.articleId == articleId }.map { it.copy() }

        override fun observeByArticle(articleId: Long): Flow<List<DownloadItem>> =
            flowOf(rows.filter { it.articleId == articleId }.map { it.copy() })

        override suspend fun getByUrl(articleId: Long, url: String): DownloadItem? =
            rows.firstOrNull { it.articleId == articleId && it.url == url }?.copy()

        override suspend fun nextPending(articleId: Long): DownloadItem? =
            rows.firstOrNull { it.articleId == articleId && it.status == DownloadStatus.PENDING }?.copy()

        override suspend fun insert(item: DownloadItem): Long {
            if (rows.any { it.articleId == item.articleId && it.url == item.url }) return -1L
            val stored = item.copy(id = nextId++)
            rows += stored
            return stored.id
        }

        override suspend fun markDownloading(id: Long, now: Long): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0 || rows[index].status != DownloadStatus.PENDING) return 0
            rows[index] = rows[index].copy(
                status = DownloadStatus.DOWNLOADING, error = null, updatedAt = now
            )
            return 1
        }

        override suspend fun markComplete(id: Long, localPath: String, bytes: Long, now: Long): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0 || rows[index].status != DownloadStatus.DOWNLOADING) return 0
            rows[index] = rows[index].copy(
                status = DownloadStatus.COMPLETE,
                localPath = localPath,
                bytes = bytes,
                error = null,
                updatedAt = now
            )
            return 1
        }

        override suspend fun markAdmissionFailed(id: Long, error: String, now: Long): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0 || rows[index].status != DownloadStatus.PENDING) return 0
            rows[index] = rows[index].copy(
                status = DownloadStatus.FAILED, error = error, updatedAt = now
            )
            return 1
        }

        override suspend fun markFailed(id: Long, error: String, now: Long): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0 || rows[index].status != DownloadStatus.DOWNLOADING) return 0
            rows[index] = rows[index].copy(
                status = DownloadStatus.FAILED, error = error, updatedAt = now
            )
            return 1
        }

        override suspend fun markRetry(id: Long, error: String, now: Long): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0 || rows[index].status != DownloadStatus.DOWNLOADING) return 0
            rows[index] = rows[index].copy(
                status = DownloadStatus.PENDING, error = error, updatedAt = now
            )
            return 1
        }

        override suspend fun requeueFailed(articleId: Long, now: Long): Int {
            var changed = 0
            for (index in rows.indices) {
                if (rows[index].articleId == articleId && rows[index].status == DownloadStatus.FAILED) {
                    rows[index] = rows[index].copy(
                        status = DownloadStatus.PENDING, error = null, updatedAt = now
                    )
                    changed++
                }
            }
            return changed
        }

        override suspend fun completedBytes(): Long =
            rows.filter { it.status == DownloadStatus.COMPLETE }.sumOf { it.bytes }

        override fun observeCompletedBytes(): Flow<Long> = flowOf(
            rows.filter { it.status == DownloadStatus.COMPLETE }.sumOf { it.bytes }
        )

        override suspend fun requeueDownloading(articleId: Long, now: Long): Int {
            var changed = 0
            for (index in rows.indices) {
                if (rows[index].articleId == articleId && rows[index].status == DownloadStatus.DOWNLOADING) {
                    rows[index] = rows[index].copy(
                        status = DownloadStatus.PENDING, error = null, updatedAt = now
                    )
                    changed++
                }
            }
            return changed
        }

        override suspend fun getAll(): List<DownloadItem> = rows.map { it.copy() }

        override suspend fun countWithStatus(status: DownloadStatus): Int =
            rows.count { it.status == status }

        override suspend fun deleteByArticle(articleId: Long) {
            rows.removeAll { it.articleId == articleId }
        }

        override suspend fun deleteAll() {
            rows.clear()
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }
    }
}
