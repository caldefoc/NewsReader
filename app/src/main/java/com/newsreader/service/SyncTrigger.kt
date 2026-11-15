package com.newsreader.service

/**
 * Why a sync run was asked for.
 *
 * The trigger rides along with every request the app enqueues, and is read back by
 * [RssSyncWorker] so that a run the user is watching can be told apart from one the scheduler woke the
 * device for. That distinction has no consumer yet — the notification work in Stage 4 is what needs to
 * know that a manual refresh must stay silent — but carrying it from the start is what stops the worker
 * from having to guess later.
 *
 * It lives beside [SyncResult] rather than in `work/` because the service layer is what consumes it;
 * `work/SyncScheduler` and `service/RssSyncWorker` both depend on this package, and putting the enum
 * here keeps that dependency pointing one way.
 */
enum class SyncTrigger {
    /** The user pulled to refresh or hit the overflow item. */
    MANUAL,

    /** The recurring background schedule. */
    PERIODIC,

    /** The optional once-a-day run at the time the user picked. */
    SCHEDULED,

    /** "Update on start" fired for the first launch of this process. */
    STARTUP,

    /** A feed the user just added is being fetched for the first time. */
    FEED_ADDED
}

/** Input-data key carrying [SyncTrigger.name] on every request the app enqueues. */
const val EXTRA_SYNC_TRIGGER = "sync_trigger"
