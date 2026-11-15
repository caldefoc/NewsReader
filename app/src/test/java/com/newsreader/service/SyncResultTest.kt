package com.newsreader.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The result type is what turns a sync into something a caller can act on, so its own rules are pinned
 * here rather than left to be inferred from the service: which failures count as retryable, and what
 * single line a user is actually shown.
 */
class SyncResultTest {

    @Test
    fun failuresAreSplitByKindRatherThanByCallerMemory() {
        val result = SyncResult(
            failures = listOf(
                failure(1L, "Timed out", FeedSyncFailure.Kind.TRANSIENT),
                failure(2L, "Bad URL", FeedSyncFailure.Kind.PERMANENT),
                failure(3L, "Offline", FeedSyncFailure.Kind.TRANSIENT)
            )
        )

        assertEquals(listOf(1L, 3L), result.transientFailures.map { it.feedId })
        assertEquals(listOf(2L), result.permanentFailures.map { it.feedId })
        assertTrue(result.hasTransientFailures)
    }

    @Test
    fun anEmptyResultIsNeitherRetryableNorVisibleAsAnError() {
        val result = SyncResult.EMPTY

        assertFalse(result.hasTransientFailures)
        assertNull(result.userVisibleError)
        assertEquals(0, result.feedsAttempted)
    }

    @Test
    fun permanentProblemsAreOfferedBeforeTransientOnes() {
        val result = SyncResult(
            failures = listOf(
                failure(1L, "Could not reach the feed", FeedSyncFailure.Kind.TRANSIENT),
                failure(2L, "That address is not a valid URL", FeedSyncFailure.Kind.PERMANENT)
            )
        )

        // A timeout usually resolves itself; a broken saved URL never will without the user. Shouting
        // the self-healing problem first would bury the one that needs action.
        assertEquals("Feed 2: That address is not a valid URL", result.userVisibleError)
    }

    @Test
    fun severalTransientFailuresCollapseIntoOneShortLine() {
        val result = SyncResult(
            failures = listOf(
                failure(1L, "a", FeedSyncFailure.Kind.TRANSIENT),
                failure(2L, "b", FeedSyncFailure.Kind.TRANSIENT),
                failure(3L, "c", FeedSyncFailure.Kind.TRANSIENT)
            )
        )

        assertEquals("3 feeds could not be reached", result.userVisibleError)
    }

    @Test
    fun aDeferralIsReportedAsNeitherSuccessNorFailure() {
        val result = SyncResult.deferred(DeferredReason.NO_NETWORK)

        assertTrue(result.wasDeferred)
        assertNull(result.userVisibleError)
        assertFalse(result.hasTransientFailures)
        assertEquals(0, result.feedsAttempted)
    }

    /**
     * Why a run happened has to survive the deferral too: a Wi-Fi-only skip during a scheduled run is
     * still a scheduled run, and the next stage decides whether to notify based on exactly this.
     */
    @Test
    fun aDeferralKeepsTheTriggerItWasAskedFor() {
        val result = SyncResult.deferred(DeferredReason.WIFI_ONLY_RESTRICTED, SyncTrigger.SCHEDULED)

        assertEquals(SyncTrigger.SCHEDULED, result.trigger)
    }

    private fun failure(
        feedId: Long,
        message: String,
        kind: FeedSyncFailure.Kind
    ) = FeedSyncFailure(feedId, "Feed $feedId", message, kind)
}
