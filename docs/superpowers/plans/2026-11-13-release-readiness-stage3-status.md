# Release Readiness — Stage 3 Status (Preferences and background work)

**Audited:** 14 November 2026 · **Closed out:** 15 November 2026
**Plan:** [`2026-11-13-release-readiness.md`](./2026-11-13-release-readiness.md) — Stage 3, Tasks 3.1–3.3
**Branch:** `release-readiness` · **Workspace:** `D:\programming\AndroidStudioProjects\NewsReader\.worktrees\release-readiness`

Every verdict below names the file, test or command that backs it. This document was written by
reading the code rather than the commits, and that difference is the whole reason it exists: the
commits claimed Stage 3 was further along than the code was.

---

## 1. Verdict

| Task | Items | Closed | Open |
|---|---:|---:|---:|
| 3.1 — Typed settings and legacy-value handling | 6 | **6** | 0 |
| 3.2 — Sync results and idempotent scheduling | 9 | **8** | 1 |
| 3.3 — Automatic cleanup and favorite retention | 4 | **4** | 0 |
| **Stage 3 total** | **19** | **18** | **1** |

| Gate | Result |
|---|---|
| `testDebugUnitTest` | **229 tests, 0 failures**, 28 classes (was 210 with 1 failure on 14 Nov) |
| `lintDebug` | `BUILD SUCCESSFUL`, 0 errors |
| `assembleDebug` | `BUILD SUCCESSFUL` |
| Stage 3's own suites | **69 tests**, all green |
| Device verification | **not performed** — no device or emulator attached |

**Stage 3 exit gate: met on behaviour, with one evidence step outstanding.** Every clause of the gate
has a test behind it (§5); the outstanding item is a device reading, not a behaviour.

---

## 2. What the 14 November audit found, and how each was closed

The audit found five issues the commit history did not reveal. All five are fixed.

| # | Finding | Fix | Commit |
|---|---|---|---|
| 1 | **The JVM suite was red.** `ReleaseReadinessLayoutTest.unsupportedPreferencesAreHidden` still asserted `auto_cleanup_days` was hidden, which Stage 3 had deliberately reversed. | Split into two tests: `imageCacheSizeStaysHiddenUntilTheLoaderHonoursIt` (still hidden, Stage 8) and `autoCleanupIsVisibleNowThatItDrivesARealSchedule` (must be reachable). The pair keeps the policy honest in both directions. | `34a7b5b` |
| 2 | **`rearmScheduled()` had no caller.** The scheduled-time update is a one-time request, so it fired once and never again unless the app happened to be launched. | The occurrence is now enqueued under a name carrying its target instant, and `RssSyncWorker` calls `rearmScheduled()` when a `SCHEDULED` run finishes. The distinct name is what makes the successor safe to enqueue from inside the running request. Reconcile clears occurrences by tag, so editing the time cannot leave two daily runs. | `f54499f` |
| 3 | **`SyncTrigger` was written onto every request but read by nothing**, and `MANUAL` had no production call site (both refresh paths ran inline). | Moved to `service/SyncTrigger.kt` beside `SyncResult` so the dependency points one way. `RssSyncWorker.triggerOf` reads it back with a safe fallback; `SyncResult` carries it; both manual refresh paths pass `MANUAL`; the add-feed request is stamped `FEED_ADDED`. | `f54499f` |
| 4 | **`CleanupWorker` had no test at all**, and nothing asserted that manual and automatic cleanup retain the same rows. | `CleanupWorkerTest` (4 cases), including `manualAndAutomaticCleanupRetainTheSameArticles`, which seeds an identical fixture twice and compares surviving guids. | `34a7b5b` |
| 5 | **26 paths of Stage 3 work were uncommitted**, including the whole result/migration/cleanup surface. | Committed as the two plan-prescribed commits, plus the stray 0-byte `app/probe9.ps1` deleted. | `34a7b5b`, `f54499f` |

Two smaller observations were also addressed: `app/probe9.ps1` (a stray empty file inside the `app`
module) is gone, and the scheduled-time row's summary now has a test covering its default rendering.

---

## 3. Item-by-item

### Task 3.1 — Typed settings and legacy-value handling → **6/6**

| Item | Evidence |
|---|---|
| Robolectric tests for every value written to default prefs | `SettingsRepositoryTest` 14/14; `everyValueWrittenToTheDefaultFileIsObserved` writes all thirteen keys and reads each back |
| One wrapper, `toLongOrNull`, 3 600 000 fallback, ≥15 min clamp, no `"settings"` consumers | `SettingsRepository.kt:15-17, 93-95`; grep over `app/src/main` finds exactly one call, the migration at `:107` |
| Legacy copy once, correct destination types, marked complete | `migrateLegacy`/`migrateFrom` `:104-128`, called first in `NewsReaderApplication.onCreate`; five tests |
| Every ListPreference default + summary, no “Not set” | `preferences.xml` defaults ×3, `summaryProvider` ×3; `everyListPreferenceDefaultRendersItsEntryLabel` |
| Run settings tests + grep | 14/14 green; grep as above |
| Commit `fix: unify settings behind a typed repository` | `368ce5b` |

### Task 3.2 — Sync results and idempotent scheduling → **8/9**

| Item | Evidence |
|---|---|
| Scheduler tests: disabled, enabled, interval, two reconciles, two boots, update-on-start, scheduled daily, cancellation; one periodic + one scheduled at most | `SyncSchedulerTest` 25/25; `twoReconcilesLeaveExactlyOnePeriodicRequest` asserts the *same request id* survives (`UPDATE`, not replace) |
| `SyncTrigger` ×5 + structured result, `Result.retry()` with exponential backoff, failure details for permanent errors | `service/SyncTrigger.kt`, `service/SyncResult.kt`, `RssSyncWorker.verdictFor`; `BackoffPolicy.EXPONENTIAL` 10 min on every request; `SyncResultTest` 6, `RssSyncWorkerSyncResultTest` 12 |
| `lastSyncAttemptTime`/`lastSyncError` columns in a tested migration; main-screen status; per-feed errors; saved ≠ fetched | `MIGRATION_5_6` + schema `6.json`; `NewsReaderDatabaseMigration5To6Test` 3/3 **with a negative control**; `FeedSyncStatusTest` 5/5; `MainActivity.renderSyncStatus`; `ManageFeedsActivity` status line |
| Every decision through `reconcile()`, unique name + `UPDATE` + constraints; uniquely named self-rearming scheduled request | `SyncScheduler.kt:56-73, 138-176, 226-230`; re-arm wired from the worker; four re-arm tests |
| Reconcile on first launch, pref changes, boot; tags; one upgrade-only `cancelAllWork()` behind `work_reconciled_v2` | `MainActivity.reconcileOnLaunch`, `SettingsFragment.onSharedPreferenceChanged` + `SCHEDULING_KEYS`, `BootReceiver`; `theFirstReconcileAfterAnUpgradeCancelsLegacyWorkExactlyOnce`, `bootNeverUsesBroadCancellationOnceTheScheduleIsReconciled`. **Deviation:** the launch hook is in `MainActivity`, not `Application.onCreate` — documented at `NewsReaderApplication.kt:48-52` because WorkManager in `Application.onCreate` breaks Robolectric's classloader |
| Global + per-feed Wi-Fi in the service; unmetered-Ethernet caveat documented | `RssSyncService.syncAllFeeds` (`TRANSPORT_WIFI` ×2); caveat at `SyncScheduler.kt:219-225`; `RssSyncServiceSettingsTest` 2/2. Per-feed policy is implemented but has no dedicated test |
| Update-on-start once per process; manual refresh with `MANUAL` | `UpdateOnStartGate` + `MainActivity:68-70`; both refresh paths pass `MANUAL`; `updateOnStartIsClaimedOncePerProcess`, `startupRequestIsTaggedByItsTrigger`, `everyShippedTriggerNameIsReadBackAsItself` |
| **Run scheduler tests, then `adb shell dumpsys jobscheduler`** | **OPEN.** Tests pass (25/25); the device inspection has never been taken because no device or emulator is available (§6) |
| Commit `fix: schedule background synchronization reliably` | `23941cf` + `f54499f` |

### Task 3.3 — Automatic cleanup and favorite retention → **4/4**

| Item | Evidence |
|---|---|
| DAO cases: cutoff, unread, favorites on/off, undated | `ArticleCacheCleanupTest` 3/3 + four `ArticleDaoTest` cases; `pubDate > 0` guard at `ArticleDao.kt:117` |
| `keepFavorites` in the query; one unique daily worker when enabled, cancelled when disabled | `deleteOldReadArticles(cutoffTime, keepFavorites)`; `SyncScheduler.reconcileCleanup` (reconciled *before* the auto-update early return); `auto_cleanup_days` in `SCHEDULING_KEYS` |
| Cleanup tests + manual/automatic equivalence | `CleanupWorkerTest` 4/4 incl. `manualAndAutomaticCleanupRetainTheSameArticles`; `SyncSchedulerTest` +4 incl. `cleanupStaysScheduledWhileAutoUpdateIsOff` |
| Commit `feat: honor automatic cleanup and favorite retention settings` | `34a7b5b` |

---

## 4. Commands actually run (15 Nov, worktree root, `JAVA_HOME` = JDK 21)

| Command | Result |
|---|---|
| `gradlew.bat testDebugUnitTest` | **229 tests, 0 failures**, 28 classes — `BUILD SUCCESSFUL` |
| `gradlew.bat lintDebug assembleDebug` | `BUILD SUCCESSFUL` in 1m17s, 0 lint errors |
| `adb devices` | empty — no device, no emulator |

Stage 3 suites from `app/build/test-results/testDebugUnitTest/*.xml`:

| Suite | Tests |
|---|---:|
| `SyncSchedulerTest` | 25 |
| `SettingsRepositoryTest` | 14 |
| `RssSyncWorkerSyncResultTest` | 12 |
| `SyncResultTest` | 6 |
| `FeedSyncStatusTest` | 5 |
| `CleanupWorkerTest` | 4 |
| `NewsReaderDatabaseMigration5To6Test` | 3 |
| **Total** | **69** |

---

## 5. Exit gate, clause by clause

| Clause | Reading | Evidence |
|---|---|---|
| Every visible update/cache preference changes observed behavior | **Met** | `update_interval`, `auto_update`, `update_on_start`, `wifi_only`, `cache_keep_days`, `auto_cleanup_days`, `keep_favorites` each have a consumer and a test. `image_cache_size` stays hidden, correctly, until Stage 8's loader exists |
| First launch and reboot are idempotent | **Met** | `launchReconcilesOncePerProcessButExplicitReconcileStillWorks`, `twoReconcilesLeaveExactlyOnePeriodicRequest`, `twoBootsLeaveExactlyOnePeriodicRequest` |
| Auto-update-off performs no background fetch | **Met** | `autoUpdateDisabledSchedulesNoPeriodicWork`, `bootDoesNotScheduleAnythingWhenAutoUpdateIsOff`; cleanup is deliberately unaffected and that is pinned too |
| Scheduled time is approximate and documented | **Met** | Documented as “around 03:30, never an alarm” (`nextScheduledDelayMillis`), and it now self-rearms — previously it fired once |
| WorkManager retry is reachable | **Met** | `verdictFor` returns `Result.retry()` for transient failures; `EXPONENTIAL` backoff with a 10-minute delay is set on every request |

---

## 6. The one open item

> “Run scheduler tests, then inspect `adb shell dumpsys jobscheduler` after first launch, preference
> changes, and two simulated boot reconciliations.”

The scheduler tests were run and pass. The `dumpsys` inspection has **not** been performed:

* `adb devices` returns an empty list; no emulator image is installed.
* Everything the inspection would reveal is asserted against a real WorkManager database instead —
  one live periodic request, none when auto-update is off, one scheduled occurrence, cleanup scheduled
  or cancelled, and no legacy requests left behind after the upgrade clear.
* It stays open rather than being re-worded, because unlike the `connectedDebugAndroidTest` items in
  Stages 0–1 this one *is* mechanically possible — it just needs a handset.

**To close it:** attach a device, install both APKs
(`adb install -r -t app-debug.apk` and the androidTest APK), start the app once, and read
`adb shell dumpsys jobscheduler | Select-String newsreader` after a launch, after toggling
Auto Update, and after two simulated boots. Expect one `feed-sync-periodic` job, none when auto-update
is off, and a `feed-cleanup-daily` job only while Auto Cleanup names a real interval. The MIUI recipe in
§10.6 of the main verification report applies to this handset.

---

## 7. Branch state

| Fact | Value |
|---|---|
| Branch | `release-readiness`, **not merged to `main`** |
| Stage 3 commits | `34a7b5b` (cleanup/favorites), `f54499f` (results, sync status, migration, re-arm, trigger) |
| Earlier Stage 3 commit | `23941cf` (scheduler scaffold) |
| Docs | `a83781c` merges `main`'s Stage 0–2 verification record into the branch; the plan's Stage 3 boxes are now ticked on the branch |
| Working tree | clean |

Merging the branch into `main` is a separate decision and has not been made.
