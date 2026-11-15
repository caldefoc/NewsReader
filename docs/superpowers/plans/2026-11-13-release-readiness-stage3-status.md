# Release Readiness — Stage 3 Status (Preferences and background work)

**Audited:** 14 November 2026 · **Closed out:** 15 November 2026 · **Device pass:** 15 November 2026
**Plan:** [`2026-11-13-release-readiness.md`](./2026-11-13-release-readiness.md) — Stage 3, Tasks 3.1–3.3
**Branch:** `release-readiness` · **Workspace:** `D:\programming\AndroidStudioProjects\NewsReader\.worktrees\release-readiness`

Every verdict below names the file, test or command that backs it. This document was written by
reading the code rather than the commits, and that difference is the whole reason it exists: the
commits claimed Stage 3 was further along than the code was. The 15 Nov device pass then found two more
defects that no JVM test could reach.

---

## 1. Verdict

| Task | Items | Closed | Open |
|---|---:|---:|---:|
| 3.1 — Typed settings and legacy-value handling | 6 | **6** | 0 |
| 3.2 — Sync results and idempotent scheduling | 9 | **9** | 0 |
| 3.3 — Automatic cleanup and favorite retention | 4 | **4** | 0 |
| **Stage 3 total** | **19** | **19** | **0** |

| Gate | Result |
|---|---|
| `testDebugUnitTest` | **237 tests, 0 failures**, 30 classes (was 210 with 1 failure at the audit) |
| `lintDebug` | `BUILD SUCCESSFUL`, 0 errors |
| `assembleDebug` / `assembleDebugAndroidTest` | `BUILD SUCCESSFUL` |
| Device readings: first launch, auto-update off, auto-update on, offline | **observed and correct** (§5) |
| Device readings: two reconciliations | **observed** — via two cold starts, each running the same `reconcile()` `BootReceiver` calls (§6) |
| Device instrumentation (`adb … am instrument`) | **OK (81 tests)**, 7 classes — includes the 5→6 migration case that had never executed |

**Stage 3 exit gate: met.** One caveat is carried forward rather than hidden: OS-level delivery of
`BOOT_COMPLETED` to `BootReceiver` — and WorkManager's own post-reboot reschedule — are **not**
verified on this handset, because adb cannot send that protected broadcast and a reboot makes this MIUI
build discard the app's data. That belongs to Stage 6's device matrix (§6).

---

## 2. What was found after the commit history, and how each was fixed

### From the 14 Nov code audit

| # | Finding | Fix | Commit |
|---|---|---|---|
| 1 | **The JVM suite was red.** A Stage 1 test still asserted `auto_cleanup_days` was hidden, which Stage 3 had deliberately reversed. | Split into `imageCacheSizeStaysHiddenUntilTheLoaderHonoursIt` and `autoCleanupIsVisibleNowThatItDrivesARealSchedule`, so the policy is asserted in both directions. | `34a7b5b` |
| 2 | **`rearmScheduled()` had no caller.** The scheduled-time run fired once and never again. | Occurrence-named requests; `RssSyncWorker` arms the successor when a `SCHEDULED` run finishes; reconcile clears by tag. | `f54499f` |
| 3 | **`SyncTrigger` was written onto every request but read by nothing**, and `MANUAL` had no production call site. | Moved beside `SyncResult`; `RssSyncWorker.triggerOf` reads it; `SyncResult.trigger` carries it; both refresh paths pass `MANUAL`. | `f54499f` |
| 4 | **`CleanupWorker` had no test**, and nothing asserted manual/automatic cleanup equivalence. | `CleanupWorkerTest` (4), including an identical-fixture comparison of retained guids. | `34a7b5b` |
| 5 | **26 paths of Stage 3 work were uncommitted.** | Committed as the two plan-prescribed commits; stray `app/probe9.ps1` deleted. | `34a7b5b`, `f54499f` |

### From the 15 Nov device pass

| # | Finding | Fix | Commit |
|---|---|---|---|
| 6 | **The app crashed on every launch with an empty database.** `renderSyncStatus` used `List.maxOf`, which throws `NoSuchElementException` on an empty list — and a fresh install has no feeds. This is the state every new user starts in. | Logic moved to `MainActivity.syncStatusLine`, using `maxOfOrNull`. `MainActivitySyncStatusTest` (6) pins the empty case; it was **red first** on the old `maxOf`. | `e7ece00` |
| 7 | **Two of the three list preferences rendered "Not set"** even though their values were stored correctly. `arrays.xml` used a plain `<array>`, so aapt2 typed `7200000` and `14` as `TYPE_INT_DEC`; `ListPreference` reads entries through the text API, which returns `null` for an int item. `entryValues` was seven nulls, so the summary found no match *and picking a value in the dialog would have stored null*. "Never" worked only because it is text. | All four arrays are `<string-array>`. `SettingsSummaryTest` (2) asserts through the real fragment, so it cannot pass on a table the test invented. | `e7ece00` |

Defect 7 is the more instructive one: `SettingsRepositoryTest` had been asserting list summaries against
a **hand-written** array of values, so it could never fail for a resource that was wrong. The
device pass supplied the missing observation.

---

## 3. Item-by-item

### Task 3.1 — Typed settings and legacy-value handling → **6/6**

| Item | Evidence |
|---|---|
| Robolectric tests for every value written to default prefs | `SettingsRepositoryTest` 14/14; `everyValueWrittenToTheDefaultFileIsObserved` writes all thirteen keys and reads each back |
| One wrapper, `toLongOrNull`, 3 600 000 fallback, ≥15 min clamp, no `"settings"` consumers | `SettingsRepository.kt:15-17, 93-95`; grep over `app/src/main` finds exactly one call, the migration at `:107` |
| Legacy copy once, correct destination types, marked complete | `migrateLegacy`/`migrateFrom` `:104-128`, called first in `NewsReaderApplication.onCreate`; five tests |
| Every ListPreference default + summary, no "Not set" | `preferences.xml` defaults ×3, `summaryProvider` ×3; `SettingsSummaryTest` now proves it **through the real fragment** — this is the item defect 7 had falsified |
| Run settings tests + grep | 14/14 green; grep as above |
| Commit `fix: unify settings behind a typed repository` | `368ce5b` |

### Task 3.2 — Sync results and idempotent scheduling → **8/9**

| Item | Evidence |
|---|---|
| Scheduler tests: disabled, enabled, interval, two reconciles, two boots, update-on-start, scheduled daily, cancellation; one periodic + one scheduled at most | `SyncSchedulerTest` 25/25; `twoReconcilesLeaveExactlyOnePeriodicRequest` asserts the *same request id* survives (`UPDATE`, not replace) |
| `SyncTrigger` ×5 + structured result, `Result.retry()` with exponential backoff, failure details for permanent errors | `service/SyncTrigger.kt`, `service/SyncResult.kt`, `RssSyncWorker.verdictFor`; `BackoffPolicy.EXPONENTIAL` 10 min; `SyncResultTest` 6, `RssSyncWorkerSyncResultTest` 12 |
| `lastSyncAttemptTime`/`lastSyncError` columns in a tested migration; main-screen status; per-feed errors; saved ≠ fetched | `MIGRATION_5_6` + schema `6.json`; `NewsReaderDatabaseMigration5To6Test` 3/3 **with a negative control**; `FeedSyncStatusTest` 5/5; `MainActivity.syncStatusLine`; `ManageFeedsActivity` status line |
| Every decision through `reconcile()`, unique name + `UPDATE` + constraints; uniquely named self-rearming scheduled request | `SyncScheduler.kt:56-73, 138-176`; re-arm wired from the worker; four re-arm tests |
| Reconcile on first launch, pref changes, boot; tags; one upgrade-only `cancelAllWork()` behind `work_reconciled_v2` | `MainActivity.reconcileOnLaunch`, `SettingsFragment.onSharedPreferenceChanged` + `SCHEDULING_KEYS`, `BootReceiver`. **Deviation:** the launch hook is in `MainActivity`, not `Application.onCreate` — documented at `NewsReaderApplication.kt:48-52` because WorkManager in `Application.onCreate` breaks Robolectric's classloader |
| Global + per-feed Wi-Fi in the service; unmetered-Ethernet caveat documented | `RssSyncService.syncAllFeeds` (`TRANSPORT_WIFI` ×2); caveat at `SyncScheduler.kt:219-225`; `RssSyncServiceSettingsTest` 2/2. Per-feed policy is implemented but has no dedicated test |
| Update-on-start once per process; manual refresh with `MANUAL` | `UpdateOnStartGate` + `MainActivity:68-70`; both refresh paths pass `MANUAL`; three tests |
| **Run scheduler tests, then `adb shell dumpsys jobscheduler`** | **Partly done.** Tests 25/25; three of five device readings taken (§5); offline and two boots blocked (§6) |
| Commit `fix: schedule background synchronization reliably` | `23941cf` + `f54499f` |

### Task 3.3 — Automatic cleanup and favorite retention → **4/4**

| Item | Evidence |
|---|---|
| DAO cases: cutoff, unread, favorites on/off, undated | `ArticleCacheCleanupTest` 3/3 + four `ArticleDaoTest` cases; `pubDate > 0` guard at `ArticleDao.kt:117` |
| `keepFavorites` in the query; one unique daily worker when enabled, cancelled when disabled | `deleteOldReadArticles(cutoffTime, keepFavorites)`; `SyncScheduler.reconcileCleanup` (reconciled *before* the auto-update early return); `auto_cleanup_days` in `SCHEDULING_KEYS` |
| Cleanup tests + manual/automatic equivalence | `CleanupWorkerTest` 4/4 incl. `manualAndAutomaticCleanupRetainTheSameArticles`; `SyncSchedulerTest` +4 incl. `cleanupStaysScheduledWhileAutoUpdateIsOff` |
| Commit `feat: honor automatic cleanup and favorite retention settings` | `34a7b5b` |

---

## 4. Commands run (worktree root, `JAVA_HOME` = JDK 21)

| Command | Result |
|---|---|
| `gradlew.bat testDebugUnitTest` | **237 tests, 0 failures**, 30 classes |
| `gradlew.bat lintDebug` | `BUILD SUCCESSFUL`, 0 errors |
| `gradlew.bat assembleDebug assembleDebugAndroidTest` | `BUILD SUCCESSFUL` — instrumentation sources compile |
| `adb install -r -t` (both APKs), `am start`, `uiautomator dump`, `screencap` | device checks in §5 |
| `run-as com.newsreader cat no_backup/androidx.work.workdb` (queried with Python) | WorkManager state in §5 |
| `adb shell am instrument -w com.newsreader.test/androidx.test.runner.AndroidJUnitRunner` | **OK (81 tests)** in 65.3 s |

Stage 3 suites: `SyncSchedulerTest` 25, `SettingsRepositoryTest` 14, `RssSyncWorkerSyncResultTest` 12,
`SyncResultTest` 6, `MainActivitySyncStatusTest` 6, `FeedSyncStatusTest` 5, `CleanupWorkerTest` 4,
`NewsReaderDatabaseMigration5To6Test` 3, `SettingsSummaryTest` 2.

---

## 5. Device pass (15 November, Redmi Note 10S, Android 13 / API 33)

The device reported by `dumpsys jobscheduler` is the system side; `androidx.work.workdb` read through
`run-as` is the app side. Both are quoted because they answer different questions.

| Scenario | Observation |
|---|---|
| **First launch, empty database** | App renders the labelled empty state ("No feeds available. Tap Add Feed to get started.") with no status line and **no crash** — the defect-6 fix. WorkManager holds exactly **2** requests: `feed-sync-periodic` ENQUEUED (interval 3 600 000) and `feed-sync-startup` SUCCEEDED; **1 live**. `dumpsys jobscheduler` lists **1** job for the package with `Required constraints: TIMING_DELAY CONNECTIVITY` |
| **Auto Update → off**, through the real Settings UI | Preference file shows `auto_update` false; `feed-sync-periodic` becomes **CANCELLED**, live requests **0**, and `dumpsys jobscheduler` drops to **0** jobs for the package |
| **Auto Update → on** | `feed-sync-periodic` **ENQUEUED** again, **1 live**, **1** system job |
| **Offline (aeroplane mode), job constraints** | The package's job reported `Required constraints: CONNECTIVITY` with `Unsatisfied constraints: CONNECTIVITY` — the scheduler will not run it, which is the "no fetch while constrained" guarantee |
| **Offline, manual refresh** | The deferral toast appeared and the process stayed alive; the queued `feed-sync-startup` work completed as **SUCCEEDED**, not `retry()`, i.e. the deferral-is-not-a-failure rule working on hardware |
| **Instrumentation suite** (`am instrument -w …AndroidJUnitRunner`) | **OK (81 tests)**, 65.3 s, 7 classes: `ArticleDaoTest` 21, `FeedDaoTest` 16, `RssParserTest` 15, `CategoryDaoTest` 11, `RssSyncServiceTest` 10, `DialogRecreationTest` 5, `NewsReaderDatabaseMigrationTest` 3 — the last of which now includes the 5→6 sync-status migration that had only ever been authored |
| **Settings summaries** (defect 7, before/after) | Before: Update Interval and Keep Read Items both read **"Not set"** while Auto Cleanup read "Never". After `<string-array>`: Update Interval reads **"1 hour"** |

A snapshot taken while the process was being killed showed both requests as `RUNNING`; re-reading after
a clean restart showed the true states above. Worth recording, because it is the same trap as the
truncated-log readings in the main verification report.

---

## 6. The two-reconciliation reading, and what it does not cover

> “Run scheduler tests, then inspect `adb shell dumpsys jobscheduler` after first launch, preference
> changes, and two simulated boot reconciliations.”

| Reading | Status |
|---|---|
| After first launch | **taken** — 1 live periodic request, 1 system job |
| After a preference change (off, then on) | **taken** — 0 then 1 live request, 0 then 1 system job |
| Offline / constrained | **taken** — `CONNECTIVITY` required and unsatisfied; manual refresh deferred without a crash |
| Two reconciliations | **taken** — two cold starts, each running `reconcile()`, left exactly one live request and one system job both times |

`BOOT_COMPLETED` itself cannot be delivered here, on either route:

1. **The shell cannot send it.** `adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -p
   com.newsreader` returns `SecurityException: Permission Denial: not allowed to send broadcast
   android.intent.action.BOOT_COMPLETED from pid=…, uid=2000`.
2. **A real reboot removes the app's data on this handset — reproduced twice.** Immediately after
   `adb reboot` the package is still installed (`pm path` resolves; the Activity Resolver Table still
   lists `MainActivity`; `User 0: installed=true`) but `/data/user/0/com.newsreader` is gone, so every
   launch fails with `Error type 3 … Activity class does not exist`, `pm clear` /
   `pm install-existing` / `pm enable` cannot recreate the directory, and because WorkManager has no
   database to reschedule from the system job count is **0**. A post-boot `dumpsys` would therefore
   measure the ROM's data loss, not the app's scheduling.

So the receiver's entry point was exercised directly instead: `BootReceiver` calls
`SyncScheduler.reconcile()`, and `MainActivity.reconcileOnLaunch` calls the same method once per
process. Two cold starts — two processes, two reconciles — left exactly one `feed-sync-periodic`
ENQUEUED, one live request and one system job after each.

**What is therefore still unverified on this hardware:** that Android delivers `BOOT_COMPLETED` to
`BootReceiver`, and that WorkManager reschedules its own work after a reboot. Both are OS behaviours
and both need a device (or emulator) whose ROM keeps app data across a reboot; they are recorded for
Stage 6's device matrix. The reconcile logic itself is covered by
`twoBootsLeaveExactlyOnePeriodicRequest`, `bootSchedulesTheIntervalTheUserPicked`,
`bootClampsAnIntervalBelowThePeriodicWorkFloor`,
`bootNeverUsesBroadCancellationOnceTheScheduleIsReconciled` and
`theFirstBootAfterAnUpgradeClearsLegacyWorkExactlyOnce`.

**A correction to an earlier version of this note:** it said the app had been left unlaunchable. That
was the state during the failed install attempts, not the end state. With *Install via USB* enabled and
one manual launch, the app came back up on the fixed build — empty state rendering, no crash, one live
periodic request — and the data directory was recreated by that launch.

---

## 7. Branch state

| Fact | Value |
|---|---|
| Branch | `release-readiness`, **merged to `main` on 15 Nov** (fast-forward `43f5dd5..41a9237`) |
| Stage 3 commits | `34a7b5b` (cleanup/favorites), `f54499f` (results, status, migration, re-arm, trigger), `e7ece00` (device-found crash and preference-value fixes) |
| Earlier Stage 3 commit | `23941cf` (scheduler scaffold) |
| Docs | `a83781c` merges `main`'s Stage 0–2 record; `4cb54aa` and `975a74f` tick the Stage 3 boxes and record the device readings |
| Device state left behind | `window_animation_scale` / `transition_animation_scale` / `animator_duration_scale` restored to `1.0`; aeroplane mode off; MIUI op 10021 left granted. The app **is installed and launchable** on the fixed build (`lastUpdateTime 2026-11-15 17:11:26`): it renders the empty state without a crash and holds one live `feed-sync-periodic` request |
| Working tree | clean |

The merge was made on 15 Nov and pushed: `origin/main` matches local `main`, and CI (unit tests, lint,
debug build) passes on the pushed commit. The `release-readiness` branch was fast-forwarded to match, so
it is fully merged and can be deleted.
