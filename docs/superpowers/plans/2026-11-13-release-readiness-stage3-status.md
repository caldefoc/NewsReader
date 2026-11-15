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
| 3.2 — Sync results and idempotent scheduling | 9 | **8** | 1 |
| 3.3 — Automatic cleanup and favorite retention | 4 | **4** | 0 |
| **Stage 3 total** | **19** | **18** | **1** |

| Gate | Result |
|---|---|
| `testDebugUnitTest` | **237 tests, 0 failures**, 30 classes (was 210 with 1 failure at the audit) |
| `lintDebug` | `BUILD SUCCESSFUL`, 0 errors |
| `assembleDebug` / `assembleDebugAndroidTest` | `BUILD SUCCESSFUL` |
| Device: first launch, auto-update off, auto-update on | **observed and correct** (§5) |
| Device: offline, two boots, instrumentation suite | **not observed** — blocked by the handset (§6) |

**Stage 3 exit gate: met on behaviour.** The single open item is a device reading whose substance is
covered by tests; §6 states exactly which readings were taken and which were not.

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
| **Settings summaries** (defect 7, before/after) | Before: Update Interval and Keep Read Items both read **"Not set"** while Auto Cleanup read "Never". After `<string-array>`: Update Interval reads **"1 hour"** |

A snapshot taken while the process was being killed showed both requests as `RUNNING`; re-reading after
a clean restart showed the true states above. Worth recording, because it is the same trap as the
truncated-log readings in the main verification report.

---

## 6. The one open item, precisely

> “Run scheduler tests, then inspect `adb shell dumpsys jobscheduler` after first launch, preference
> changes, and two simulated boot reconciliations.”

| Reading | Status |
|---|---|
| After first launch | **taken** — 1 live periodic request, 1 system job |
| After a preference change (off, then on) | **taken** — 0 then 1 live request, 0 then 1 system job |
| Offline / constrained | **not taken** |
| Two boot reconciliations | **not taken** |

Two independent blockers, both environmental:

1. **`BOOT_COMPLETED` cannot be sent from the shell.**
   `adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -p com.newsreader` returns
   `SecurityException: Permission Denial: not allowed to send broadcast android.intent.action.BOOT_COMPLETED
   from pid=…, uid=2000`. A real reboot is the only way to deliver it.
2. **A real reboot breaks the install on this handset.** After `adb reboot`, the package remained
   installed (`pm path` resolved, Activity Resolver Table still listed `MainActivity`) but
   `/data/user/0/com.newsreader` was **gone**, every later launch failed with
   `Error type 3 … Activity class does not exist`, and `pm clear` / `pm install-existing` / `pm enable`
   could not recreate the data directory. Reinstalling is refused with
   `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user` — the MIUI **Install via USB** developer
   toggle, which the main verification report already records as reverting on this device (§10.7).

The boot *logic* remains covered by `twoBootsLeaveExactlyOnePeriodicRequest`,
`bootSchedulesTheIntervalTheUserPicked`, `bootClampsAnIntervalBelowThePeriodicWorkFloor`,
`bootNeverUsesBroadCancellationOnceTheScheduleIsReconciled` and
`theFirstBootAfterAnUpgradeClearsLegacyWorkExactlyOnce`.

**To finish:** re-enable *Settings → Developer options → Install via USB* on the handset, then
`adb install -r -t` both APKs, and run (a) the whole instrumentation package via `am instrument`,
(b) the offline reading with aeroplane mode, and (c) one boot reading per reboot. The MIUI op-10021
recipe and the animation scales from §10.6 of the main report still apply.

---

## 7. Branch state

| Fact | Value |
|---|---|
| Branch | `release-readiness`, **not merged to `main`** |
| Stage 3 commits | `34a7b5b` (cleanup/favorites), `f54499f` (results, status, migration, re-arm, trigger), `e7ece00` (device-found crash and preference-value fixes) |
| Earlier Stage 3 commit | `23941cf` (scheduler scaffold) |
| Docs | `a83781c` merges `main`'s Stage 0–2 record; `4cb54aa` ticks the Stage 3 boxes; Stage 3 notes updated with the device results |
| Working tree | clean |

Merging the branch into `main` is a separate decision and has not been made.
