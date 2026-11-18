package com.newsreader.service

/**
 * What one sync run actually achieved, per feed, instead of the old all-or-nothing `Unit`.
 *
 * Before this, a routine sync looked successful whether it fetched ten feeds or none: the service
 * caught every exception, logged it, and returned. Callers therefore had nothing to show the user and
 * WorkManager had nothing to decide retry-versus-fail with, so a feed whose saved URL was nonsense was
 * retried forever while a feed that timed out once was reported as if it had updated.
 */
data class SyncResult(
    /** Row ids of articles that were genuinely new. Repaired guids are excluded by construction. */
    val insertedArticleIds: List<Long> = emptyList(),
    val failures: List<FeedSyncFailure> = emptyList(),
    /** How many feeds were actually fetched. Zero alongside no failures means nothing was tried. */
    val feedsAttempted: Int = 0,
    /** The run never started fetching, because the connection policy said so. Not a failure. */
    val deferredReason: DeferredReason? = null,
    /**
     * Why this run was started. Carried on the result rather than left implicit in the caller, so a
     * consumer can tell a run the user is watching from one the scheduler woke the device for without
     * having to re-derive it from where the call came from.
     */
    val trigger: SyncTrigger = SyncTrigger.PERIODIC,
    val syncedFeeds: List<FeedSyncOutcome.Synced> = emptyList()
) {
    val transientFailures: List<FeedSyncFailure>
        get() = failures.filter { it.kind == FeedSyncFailure.Kind.TRANSIENT }

    val permanentFailures: List<FeedSyncFailure>
        get() = failures.filter { it.kind == FeedSyncFailure.Kind.PERMANENT }

    val hasTransientFailures: Boolean
        get() = transientFailures.isNotEmpty()

    val wasDeferred: Boolean
        get() = deferredReason != null

    /**
     * One line for the main screen. Permanent problems are named first because they need the user to
     * act; a timeout mostly fixes itself and should not shout over them.
     */
    val userVisibleError: String?
        get() {
            if (failures.isEmpty()) return null
            val permanent = permanentFailures
            return if (permanent.isNotEmpty()) {
                val first = permanent.first()
                if (permanent.size == 1) {
                    "${first.feedName}: ${first.message}"
                } else {
                    "${first.feedName} and ${permanent.size - 1} more failing"
                }
            } else {
                if (transientFailures.size == 1) {
                    "${transientFailures.first().feedName}: ${transientFailures.first().message}"
                } else {
                    "${failures.size} feeds could not be reached"
                }
            }
        }

    companion object {
        val EMPTY = SyncResult()

        fun deferred(reason: DeferredReason, trigger: SyncTrigger = SyncTrigger.PERIODIC) =
            SyncResult(deferredReason = reason, trigger = trigger)
    }
}

/**
 * One feed's failed attempt. [Kind] decides what happens next, and the distinction is the whole point:
 * a retryable problem must reach `Result.retry()` or the fetch is silently lost until the next
 * interval, while a permanent one must not retry forever on a URL the user has to correct.
 */
data class FeedSyncFailure(
    val feedId: Long,
    val feedName: String,
    val message: String,
    val kind: Kind
) {
    enum class Kind { TRANSIENT, PERMANENT }
}

/** Why no feed was fetched at all. Reported to the user, but never retried as an error. */
enum class DeferredReason {
    NO_NETWORK,
    WIFI_ONLY_RESTRICTED
}

/**
 * The result of fetching one feed. A failure travels back as a value rather than an exception because
 * the batch has to keep going after it, and the caller needs to know *why* it stopped getting articles
 * for that one feed — information an exception type alone could not carry once the service caught and
 * logged everything.
 */
sealed interface FeedSyncOutcome {
    data class Synced(
        val insertedArticleIds: List<Long>,
        val feedId: Long,
        val displayName: String,
        val isInitialImport: Boolean
    ) : FeedSyncOutcome
    data class Failed(val failure: FeedSyncFailure) : FeedSyncOutcome
}
